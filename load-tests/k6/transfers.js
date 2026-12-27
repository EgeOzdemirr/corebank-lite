// Load test of transfers through the gateway (docs/performance.md), run by scripts/load-test.sh in the k6 image.
//
// setup: creates the synthetic load customers in Keycloak (admin API; skipped when they exist), opens two accounts for
//   each and one shared "hot" account as accountadmin1, every account with the same opening deposit.
// warmup: the rate rises to TRANSFERS_PER_SECOND; its requests are tagged scenario=warmup and left out of the results.
// measure: TRANSFERS_PER_SECOND iterations per second for MEASURE_DURATION, each a transfer below the approval
//   threshold from one of the customer's own accounts (to the hot account or to another customer's account) or a
//   balance read.
// teardown: waits for unfinished transfers, then checks that the money of the load accounts is conserved: their
//   balances add up to their opening deposits, since every transfer stays among them.
//
// Each virtual user acts as one customer (its number modulo LOAD_CUSTOMERS), so the per-user limits of the gateway
// (ADR-0015) see each customer's share of the rate only. Nothing here is personal data: names and TCKNs are synthetic.
import http from 'k6/http';
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import { Counter, Gauge } from 'k6/metrics';

const GATEWAY_URL = required('GATEWAY_URL');
const KEYCLOAK_URL = required('KEYCLOAK_URL');
const DEMO_PASSWORD = required('COREBANK_DEMO_USER_PASSWORD');
const KEYCLOAK_ADMIN_USERNAME = required('KEYCLOAK_ADMIN_USERNAME');
const KEYCLOAK_ADMIN_PASSWORD = required('KEYCLOAK_ADMIN_PASSWORD');

const TRANSFERS_PER_SECOND = positiveInteger('TRANSFERS_PER_SECOND', 40);
const LOAD_CUSTOMERS = positiveInteger('LOAD_CUSTOMERS', 50);
const WARMUP_DURATION = __ENV.WARMUP_DURATION || '1m';
const MEASURE_DURATION = __ENV.MEASURE_DURATION || '5m';
seconds(WARMUP_DURATION);
seconds(MEASURE_DURATION);

const ACCOUNTS_PER_CUSTOMER = 2;
const OPENING_DEPOSIT_CENTS = 10000000; // 100 000.00 TRY: far below the daily limit's reach at these amounts
const SMALLEST_TRANSFER_CENTS = 100;
const LARGEST_TRANSFER_CENTS = 5000; // 50.00 TRY: far below the approval threshold, so every transfer posts at once
const HOT_ACCOUNT_SHARE = 0.2;
const BALANCE_READ_SHARE = 0.1;
const TOKEN_REFRESH_MARGIN_SECONDS = 30;
const SETUP_PAUSE_SECONDS = 0.1; // keeps accountadmin1 under the gateway's per-user limit while accounts are opened
const UNFINISHED_TRANSFER_WAIT_SECONDS = 10;
const LOAD_CUSTOMER_ID_PREFIX = 'c2000000-0000-4000-8000-';
const HOT_ACCOUNT_CUSTOMER_ID = 'c2000000-0000-4000-8000-ffffffffffff';
const FIRST_NAMES = ['Ayse', 'Mehmet', 'Zeynep', 'Mustafa', 'Elif', 'Emre', 'Selin', 'Burak', 'Deniz', 'Kerem'];
const LAST_NAMES = ['Yilmaz', 'Kaya', 'Demir', 'Sahin', 'Celik', 'Yildiz', 'Aydin', 'Ozturk', 'Arslan', 'Dogan'];

const transfersPosted = new Counter('transfers_posted');
const transfersFailed = new Counter('transfers_failed');
const transfersUnknown = new Counter('transfers_unknown_outcome');
const rateLimited = new Counter('rate_limited');
const moneyDifferenceCents = new Gauge('money_difference_cents');

const SCENARIO_DEFAULTS = {
  exec: 'traffic',
  timeUnit: '1s',
  preAllocatedVUs: LOAD_CUSTOMERS,
  maxVUs: LOAD_CUSTOMERS * 4,
};

export const options = {
  scenarios: {
    warmup: {
      ...SCENARIO_DEFAULTS,
      executor: 'ramping-arrival-rate',
      startRate: 1,
      stages: [{ target: TRANSFERS_PER_SECOND, duration: WARMUP_DURATION }],
    },
    measure: {
      ...SCENARIO_DEFAULTS,
      executor: 'constant-arrival-rate',
      rate: TRANSFERS_PER_SECOND,
      duration: MEASURE_DURATION,
      startTime: WARMUP_DURATION,
    },
  },
  // Only the measured phase counts; the submetrics named here are what the summary reports.
  thresholds: {
    'http_req_failed{scenario:measure}': ['rate<0.01'],
    'http_req_duration{scenario:measure,name:transfer}': ['p(95)<1000'],
    'http_req_duration{scenario:measure,name:balance}': ['p(95)<500'],
    'http_reqs{scenario:measure}': ['count>0'],
    'rate_limited{scenario:measure}': ['count==0'],
    'transfers_failed{scenario:measure}': ['count==0'],
    'transfers_posted{scenario:measure}': ['count>0'],
    'transfers_unknown_outcome{scenario:measure}': ['count>=0'],
    // Iterations k6 could not start on time, for instance while every VU waited on a slow response: the arrival rate
    // was then lower than asked. Reported, not a failure.
    'dropped_iterations{scenario:measure}': ['count>=0'],
    money_difference_cents: ['value==0'],
  },
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  setupTimeout: '5m',
  teardownTimeout: '5m',
};

function required(name) {
  const value = __ENV[name];
  if (!value) {
    throw new Error(`${name} is not set`);
  }
  return value;
}

function positiveInteger(name, fallback) {
  const value = Number.parseInt(__ENV[name] || `${fallback}`, 10);
  if (!(value > 0)) {
    throw new Error(`${name} must be a positive integer`);
  }
  return value;
}

function randomInteger(lowest, highest) {
  return lowest + Math.floor(Math.random() * (highest - lowest + 1));
}

function pick(values) {
  return values[Math.floor(Math.random() * values.length)];
}

function amount(cents) {
  return `${Math.floor(cents / 100)}.${String(cents % 100).padStart(2, '0')}`;
}

// The API's amounts always have two decimals (scale 2); counted in cents, never as a floating point number.
function cents(value) {
  return Number.parseInt(value.replace('.', ''), 10);
}

function seconds(duration) {
  const match = /^(\d+)(s|m)$/.exec(duration);
  if (match === null) {
    throw new Error(`a duration like 90s or 5m was expected, not ${duration}`);
  }
  return Number.parseInt(match[1], 10) * (match[2] === 'm' ? 60 : 1);
}

// A synthetic TCKN that passes the checksum (CLAUDE.md: algorithm-valid synthetic values only).
function syntheticTckn() {
  const digits = [randomInteger(1, 9)];
  for (let position = 1; position < 9; position++) {
    digits.push(randomInteger(0, 9));
  }
  const oddSum = digits[0] + digits[2] + digits[4] + digits[6] + digits[8];
  const evenSum = digits[1] + digits[3] + digits[5] + digits[7];
  digits.push((((oddSum * 7 - evenSum) % 10) + 10) % 10);
  digits.push(digits.reduce((sum, digit) => sum + digit, 0) % 10);
  return digits.join('');
}

function customerId(number) {
  return LOAD_CUSTOMER_ID_PREFIX + String(number).padStart(12, '0');
}

function login(username, password, realm = 'corebank', clientId = 'corebank-cli') {
  const response = http.post(
    `${KEYCLOAK_URL}/realms/${realm}/protocol/openid-connect/token`,
    { client_id: clientId, grant_type: 'password', username, password },
    { tags: { name: 'login' } },
  );
  if (response.status !== 200) {
    throw new Error(`login of ${username} failed with ${response.status}`);
  }
  const body = response.json();
  return { token: body.access_token, expiresAt: Date.now() + body.expires_in * 1000 };
}

function bearer(token, name, extraHeaders = {}) {
  return {
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json', ...extraHeaders },
    tags: { name },
  };
}

function createLoadCustomer(adminToken, number) {
  const username = `load-customer-${String(number).padStart(3, '0')}`;
  const response = http.post(`${KEYCLOAK_URL}/admin/realms/corebank/users`, JSON.stringify({
    username,
    email: `${username}@corebank.invalid`,
    emailVerified: true,
    enabled: true,
    groups: ['/customers'],
    attributes: { customer_id: [customerId(number)] },
    credentials: [{ type: 'password', value: DEMO_PASSWORD, temporary: false }],
  }), bearer(adminToken, 'setup'));
  // 409: created by an earlier run on the same stack.
  if (response.status !== 201 && response.status !== 409) {
    throw new Error(`creating ${username} failed with ${response.status}`);
  }
  return { username, customerId: customerId(number) };
}

function openAccount(adminToken, owner) {
  const response = http.post(`${GATEWAY_URL}/api/v1/accounts`, JSON.stringify({
    customerId: owner,
    holderName: `${pick(FIRST_NAMES)} ${pick(LAST_NAMES)}`,
    holderTckn: syntheticTckn(),
    currency: 'TRY',
    openingDeposit: amount(OPENING_DEPOSIT_CENTS),
  }), bearer(adminToken, 'setup'));
  if (response.status !== 201) {
    throw new Error(`opening an account failed with ${response.status}`);
  }
  sleep(SETUP_PAUSE_SECONDS);
  const account = response.json();
  return { id: account.accountId, iban: account.iban };
}

export function setup() {
  const keycloakAdmin = login(KEYCLOAK_ADMIN_USERNAME, KEYCLOAK_ADMIN_PASSWORD, 'master', 'admin-cli');
  const accountAdmin = login('accountadmin1', DEMO_PASSWORD);
  const customers = [];
  for (let number = 1; number <= LOAD_CUSTOMERS; number++) {
    const customer = createLoadCustomer(keycloakAdmin.token, number);
    customer.accounts = [];
    for (let index = 0; index < ACCOUNTS_PER_CUSTOMER; index++) {
      customer.accounts.push(openAccount(accountAdmin.token, customer.customerId));
    }
    customers.push(customer);
  }
  const hotAccount = openAccount(accountAdmin.token, HOT_ACCOUNT_CUSTOMER_ID);
  // Part of every idempotency key: a later run on the same stack, as the same customers, must not repeat a key.
  const runId = Date.now().toString(36);
  return { customers, hotAccount, runId };
}

// One token per virtual user, renewed shortly before it expires (300 s in the realm).
let session = null;

function tokenFor(customer) {
  if (session === null || session.expiresAt - Date.now() < TOKEN_REFRESH_MARGIN_SECONDS * 1000) {
    session = login(customer.username, DEMO_PASSWORD);
  }
  return session.token;
}

function otherCustomersAccount(data, customer) {
  let target = pick(data.customers);
  while (target.username === customer.username) {
    target = pick(data.customers);
  }
  return pick(target.accounts);
}

function readBalance(token, account) {
  const response = http.get(`${GATEWAY_URL}/api/v1/accounts/${account.id}/balance`,
    bearer(token, 'balance'));
  countRateLimited(response);
  check(response, { 'balance read': (result) => result.status === 200 });
}

function sendTransfer(runId, token, source, target) {
  const response = http.post(`${GATEWAY_URL}/api/v1/transfers`, JSON.stringify({
    sourceAccountId: source.id,
    targetIban: target.iban,
    beneficiaryName: 'Yuk Testi Alici',
    amount: { amount: amount(randomInteger(SMALLEST_TRANSFER_CENTS, LARGEST_TRANSFER_CENTS)), currency: 'TRY' },
    channel: 'INTERNET_BANKING',
  }), bearer(token, 'transfer', {
    'Idempotency-Key': `load-${runId}-${exec.scenario.name}-${exec.vu.idInTest}-${exec.vu.iterationInInstance}`,
  }));
  countRateLimited(response);
  if (response.status === 202) {
    transfersUnknown.add(1);
    return;
  }
  const posted = response.status === 201 && response.json('status') === 'POSTED';
  if (posted) {
    transfersPosted.add(1);
  } else {
    transfersFailed.add(1);
    reportFailure(response);
  }
  check(response, { 'transfer posted': () => posted });
}

// Status and error code only: the body of a refusal names no person, but nothing more is needed to explain it.
function reportFailure(response) {
  let code = '-';
  try {
    code = response.json('errorCode') || '-';
  } catch (error) {
    code = 'no JSON body';
  }
  console.warn(`transfer not posted: HTTP ${response.status}, ${code}, scenario ${exec.scenario.name}`);
}

function countRateLimited(response) {
  if (response.status === 429) {
    rateLimited.add(1);
  }
}

export function traffic(data) {
  const customer = data.customers[(exec.vu.idInTest - 1) % data.customers.length];
  const token = tokenFor(customer);
  const source = pick(customer.accounts);
  const choice = Math.random();
  if (choice < BALANCE_READ_SHARE) {
    readBalance(token, source);
  } else if (choice < BALANCE_READ_SHARE + HOT_ACCOUNT_SHARE) {
    sendTransfer(data.runId, token, source, data.hotAccount);
  } else {
    sendTransfer(data.runId, token, source, otherCustomersAccount(data, customer));
  }
}

export function teardown(data) {
  sleep(UNFINISHED_TRANSFER_WAIT_SECONDS);
  const accountAdmin = login('accountadmin1', DEMO_PASSWORD);
  const accounts = data.customers.flatMap((customer) => customer.accounts).concat([data.hotAccount]);
  let totalCents = 0;
  for (const account of accounts) {
    const response = http.get(`${GATEWAY_URL}/api/v1/accounts/${account.id}/balance?reason=INVESTIGATION`,
      bearer(accountAdmin.token, 'setup'));
    if (response.status !== 200) {
      throw new Error(`reading a balance failed with ${response.status}`);
    }
    totalCents += cents(response.json('balance.amount'));
    sleep(SETUP_PAUSE_SECONDS);
  }
  const difference = totalCents - accounts.length * OPENING_DEPOSIT_CENTS;
  moneyDifferenceCents.add(difference);
  console.log(`money of the ${accounts.length} load accounts: ${amount(totalCents)} TRY, `
    + `opening deposits ${amount(accounts.length * OPENING_DEPOSIT_CENTS)} TRY, difference ${difference} cents`);
}

function metricValues(data, name) {
  return data.metrics[name] ? data.metrics[name].values : {};
}

function latencies(trend) {
  return `p50 ${milliseconds(trend.med)}, p90 ${milliseconds(trend['p(90)'])}, p95 ${milliseconds(trend['p(95)'])}, `
    + `p99 ${milliseconds(trend['p(99)'])}, max ${milliseconds(trend.max)}`;
}

function milliseconds(value) {
  return value === undefined ? '-' : `${value.toFixed(1)} ms`;
}

export function handleSummary(data) {
  const transfer = metricValues(data, 'http_req_duration{scenario:measure,name:transfer}');
  const balance = metricValues(data, 'http_req_duration{scenario:measure,name:balance}');
  const requests = metricValues(data, 'http_reqs{scenario:measure}');
  const failed = metricValues(data, 'http_req_failed{scenario:measure}');
  const lines = [
    `measured: ${TRANSFERS_PER_SECOND} iterations/s for ${MEASURE_DURATION} after a ${WARMUP_DURATION} warm-up, `
      + `${LOAD_CUSTOMERS} customers`,
    `requests: ${requests.count} (${(requests.count / seconds(MEASURE_DURATION)).toFixed(1)}/s), `
      + `failed ${((failed.rate || 0) * 100).toFixed(2)} %`,
    `transfer: ${latencies(transfer)}`,
    `balance:  ${latencies(balance)}`,
    `measured transfers: posted ${metricValues(data, 'transfers_posted{scenario:measure}').count || 0}, `
      + `failed ${metricValues(data, 'transfers_failed{scenario:measure}').count || 0}, `
      + `unknown outcome ${metricValues(data, 'transfers_unknown_outcome{scenario:measure}').count || 0}, `
      + `rate limited ${metricValues(data, 'rate_limited{scenario:measure}').count || 0}, `
      + `iterations dropped ${metricValues(data, 'dropped_iterations{scenario:measure}').count || 0}`,
    `whole run (warm-up included): posted ${metricValues(data, 'transfers_posted').count || 0}, `
      + `failed ${metricValues(data, 'transfers_failed').count || 0}, `
      + `unknown outcome ${metricValues(data, 'transfers_unknown_outcome').count || 0}, `
      + `rate limited ${metricValues(data, 'rate_limited').count || 0}`,
    `money difference: ${metricValues(data, 'money_difference_cents').value} cents`,
  ];
  return {
    stdout: `${lines.join('\n')}\n`,
    '/results/summary.json': JSON.stringify(data, null, 2),
  };
}
