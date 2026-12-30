import { TestBed } from '@angular/core/testing';
import { PageTest } from '../testing/page-test';
import { ControlPage } from './control-page';
import { ControlsPage } from './controls-page';
import { FindingsPage } from './findings-page';
import { RunPage } from './run-page';
import {
  breach,
  control,
  finding,
  overview,
  run,
  RUN_ID,
  runSummary,
} from './testing/itgc-samples';

const CONTROLS = '/api/v1/itgc/controls';
const RUNS = '/api/v1/itgc/control-runs';
const FINDINGS = '/api/v1/itgc/findings';
const REVIEWER = ['ITGC_REVIEWER'];

/** The text of the cells of a table's row, the first row being 0. */
function cells(page: PageTest<unknown>, row: number): string[] {
  const rows = page.element.querySelectorAll('tbody tr');
  return [...rows[row].querySelectorAll('td')].map((cell) =>
    (cell.textContent ?? '').replace(/\s+/g, ' ').trim(),
  );
}

describe('ControlsPage', () => {
  it('says how regularly each control ran, and what it found that nobody accepted', async () => {
    const page = new PageTest(ControlsPage, REVIEWER, {});
    await page.answer(CONTROLS, overview(control()));

    expect(page.text).toContain('Audit period from 2026-12-09');
    const shown = cells(page, 0);
    expect(shown[0]).toContain('Roles that must not meet are held apart');
    expect(shown[1]).toContain('NOT_EFFECTIVE');
    expect(shown[2]).toBe('2');
    expect(shown.slice(4)).toEqual(['6 h 0 min', '5', '1', '3', '1 d 0 h', '1 d 4 h']);
    expect(page.element.querySelector(`a[href="/itgc-runs/${RUN_ID}"]`)).not.toBeNull();
    expect(page.element.querySelector('a[href="/itgc-controls/ITGC-SOD-01"]')).not.toBeNull();
  });

  it('lists a control that has never run, and names a missing source as no clean result', async () => {
    const page = new PageTest(ControlsPage, REVIEWER, {});
    const withoutSource = runSummary({
      outcome: 'SOURCE_UNAVAILABLE',
      unavailableReason: 'NO_ANSWER',
    });
    await page.answer(
      CONTROLS,
      overview(
        control({ controlId: 'ITGC-ZZ-01', latestRun: null, continuity: null }),
        control({ latestRun: withoutSource }),
      ),
    );

    expect(cells(page, 0)[1]).toBe('never run');
    expect(cells(page, 1)[1]).toContain('SOURCE_UNAVAILABLE (NO_ANSWER)');
    expect(cells(page, 1)[2]).toBe('not known');
  });

  it('tells nothing to test from a missing source, and marks verdicts on nothing', async () => {
    const page = new PageTest(ControlsPage, REVIEWER, {});
    const continuity = control().continuity!;
    await page.answer(
      CONTROLS,
      overview(
        control({
          latestRun: runSummary({
            outcome: 'SOURCE_UNAVAILABLE',
            unavailableReason: 'NOTHING_TO_TEST',
          }),
          continuity: { ...continuity, runsWithNothingToTest: 1, verdictsOnEmptyPopulation: 2 },
        }),
        control({
          latestRun: runSummary({ outcome: 'EFFECTIVE', verdictOnEmptyPopulation: true }),
        }),
      ),
    );

    expect(cells(page, 0)[1]).toContain('NOTHING_TO_TEST (no verdict)');
    expect(cells(page, 0)[1]).not.toContain('SOURCE_UNAVAILABLE');
    expect(cells(page, 0)[5]).toBe('5 2 EFFECTIVE on an empty population');
    expect(cells(page, 0)[6]).toBe('1 1 with nothing to test');
    expect(cells(page, 1)[1]).toContain('EFFECTIVE (given on an empty population)');
  });

  it('says why the controls cannot be shown', async () => {
    const page = new PageTest(ControlsPage, ['AUDIT_READ'], {});
    await page.fail(CONTROLS, 403);

    expect(page.text).toContain('Your roles do not allow this list.');
  });
});

describe('ControlPage', () => {
  it('lists the runs of its control only, each leading to its report', async () => {
    const page = new PageTest(ControlPage, REVIEWER, { controlId: 'ITGC-SOD-01' });
    const request = await page.answer(RUNS, { runs: [runSummary()] });

    expect(request.request.params.get('control')).toBe('ITGC-SOD-01');
    expect(cells(page, 0).slice(1)).toEqual([
      'NOT_EFFECTIVE',
      'v1, sod-matrix v2',
      '21',
      '3',
      '1',
      '4',
    ]);
    expect(page.element.querySelector(`a[href="/itgc-runs/${RUN_ID}"]`)).not.toBeNull();
  });

  it('says so if the control has never run, or its runs cannot be read', async () => {
    const page = new PageTest(ControlPage, REVIEWER, { controlId: 'ITGC-ZZ-01' });
    await page.answer(RUNS, { runs: [] });
    expect(page.text).toContain('This control has never run.');

    page.show({ controlId: 'wrong' });
    await page.fail(RUNS, 400);
    expect(page.text).toContain('HTTP 400');
  });
});

describe('RunPage', () => {
  const url = `${RUNS}/${RUN_ID}`;

  it('shows the findings, the sample with its facts and the report lines by their kind', async () => {
    const page = new PageTest(RunPage, REVIEWER, { runId: RUN_ID });
    const line = (kind: string, name: string) => ({
      kind,
      subjectId: name,
      subjectName: name,
      facts: { reason: `why ${name}` },
    });
    await page.answer(
      url,
      run({
        findings: [breach({ riskAcceptanceId: 'RA-2026-001' })],
        evidence: [
          line('PRIVILEGED_ACCOUNT', 'svc1'),
          line('OTHER', 'o1'),
          line('PRIVILEGED_ACCOUNT', 'svc2'),
        ],
      }),
    );

    expect(cells(page, 0)).toEqual([
      'CONFLICTING_ROLES',
      'login1',
      'AML_ANALYST + AML_SUPERVISOR',
      'RA-2026-001',
    ]);
    expect(page.text).toContain('Drawn with the seed 5eed');
    expect(cells(page, 1)).toEqual(['login2', 'id-2', 'kindPERSON']);
    const headings = [...page.element.querySelectorAll('h2')].map((heading) => heading.textContent);
    expect(headings).toEqual(['Findings', 'Sample', 'PRIVILEGED_ACCOUNT', 'OTHER']);
    expect(page.text).toContain('why svc2');
    expect(page.text).not.toContain('Before the audit period');
  });

  it('leads an auditor, and nobody else, from a sampled decision to its notes', async () => {
    const item = (subjectId: string, facts: Record<string, string> = {}) => ({
      subjectId,
      subjectName: 'a decision',
      facts,
    });
    const sampled = run({
      sample: {
        seed: '5eed',
        items: [
          item('CASE_RECORD:c1'),
          item('DISMISSAL_RECORD:a1'),
          item('event-1', { caseId: 'c2' }),
          item('id-1'),
        ],
      },
    });
    const auditor = new PageTest(RunPage, ['AUDIT_READ'], { runId: RUN_ID });
    await auditor.answer(url, sampled);
    const links = [...auditor.element.querySelectorAll('a[href^="/aml-notes"]')];
    expect(links.map((link) => link.getAttribute('href'))).toEqual([
      '/aml-notes?case=c1',
      '/aml-notes?alert=a1',
      '/aml-notes?case=c2',
    ]);

    TestBed.resetTestingModule();
    const reviewer = new PageTest(RunPage, REVIEWER, { runId: RUN_ID });
    await reviewer.answer(url, sampled);
    expect(reviewer.element.querySelector('a[href^="/aml-notes"]')).toBeNull();
  });

  it('never calls a run clean that could not test everything', async () => {
    const page = new PageTest(RunPage, REVIEWER, { runId: RUN_ID });
    await page.answer(
      url,
      run({
        outcome: 'SOURCE_UNAVAILABLE',
        period: null,
        population: null,
        sample: null,
        findings: [],
        unavailableTests: [{ test: 'UNUSED_ACCOUNT', reason: 'OBSERVED_TOO_SHORT' }],
      }),
    );

    expect(page.text).toContain('UNUSED_ACCOUNT (OBSERVED_TOO_SHORT)');
    expect(page.text).toContain('this is no clean result');
    expect(page.text).toContain('from before there were periods');
    expect(page.text).not.toContain('Sample');
  });

  it('says what a run that tested nothing is worth', async () => {
    const page = new PageTest(RunPage, REVIEWER, { runId: RUN_ID });
    const nothing = run({ population: { size: 0, sha256: 'e3b0' }, findings: [] });
    await page.answer(
      url,
      run({ ...nothing, outcome: 'EFFECTIVE', verdictOnEmptyPopulation: true }),
    );
    expect(page.text).toContain('EFFECTIVE (given on an empty population)');
    expect(page.text).toContain('it proves nothing');
    expect(page.text).toContain('this is no clean result');

    TestBed.resetTestingModule();
    const today = new PageTest(RunPage, REVIEWER, { runId: RUN_ID });
    await today.answer(
      url,
      run({
        ...nothing,
        outcome: 'SOURCE_UNAVAILABLE',
        unavailableReason: 'NOTHING_TO_TEST',
        unavailableTests: [{ test: 'WHOLE_POPULATION', reason: 'NOTHING_TO_TEST' }],
      }),
    );
    expect(today.text).toContain('NOTHING_TO_TEST (no verdict)');
    expect(today.text).toContain('held nothing in the audit period to test');
    expect(today.text).not.toContain('SOURCE_UNAVAILABLE');
  });

  it('keeps what happened before the period apart', async () => {
    const page = new PageTest(RunPage, REVIEWER, { runId: RUN_ID });
    await page.answer(
      url,
      run({
        outcome: 'EFFECTIVE',
        findings: [],
        beforePeriod: {
          populationSize: 5,
          findingCount: 1,
          acceptedFindingCount: 0,
          findings: [breach({ code: 'PUSHED_WITHOUT_REVIEW' })],
        },
      }),
    );

    expect(page.text).toContain('FindingsNone.Before the audit period 5 items tested');
    expect(cells(page, 0)[0]).toBe('PUSHED_WITHOUT_REVIEW');
  });

  it('says why a run cannot be shown', async () => {
    const page = new PageTest(RunPage, REVIEWER, { runId: RUN_ID });
    await page.fail(url, 404);

    expect(page.text).toContain('Nothing was found at this address.');
  });
});

describe('FindingsPage', () => {
  const resolved = finding({ state: 'RESOLVED', resolvedAt: '2026-12-25T12:00:00Z' });

  it('shows when each finding was opened and resolved, and how long that took', async () => {
    const page = new PageTest(FindingsPage, REVIEWER, {});
    await page.answer(FINDINGS, {
      findings: [
        finding({ state: 'RISK_ACCEPTED', riskAcceptanceId: 'RA-2026-001', beforePeriod: true }),
        resolved,
      ],
    });

    expect(cells(page, 0)[4]).toBe('RISK_ACCEPTED (RA-2026-001) before the audit period');
    expect(cells(page, 0)[6]).toContain('last found 2026-12-2');
    expect(cells(page, 0)[7]).toBe('-');
    expect(cells(page, 1)[7]).toBe('1 d 6 h');
  });

  it('shows one state when the address or the person asks for it', async () => {
    const page = new PageTest(FindingsPage, REVIEWER, { state: 'OPEN' });
    await page.answer(FINDINGS, { findings: [resolved] });
    expect(page.text).toContain('No such findings.');

    const navigate = vi.spyOn(page.router, 'navigate').mockResolvedValue(true);
    await page.set<HTMLSelectElement>('select', 'RESOLVED', 'change');
    await page.set<HTMLSelectElement>('select', '', 'change');
    expect(navigate.mock.calls.map((call) => call[1]?.queryParams)).toEqual([
      { state: 'RESOLVED' },
      { state: null },
    ]);
  });

  it('says why the findings cannot be shown', async () => {
    const page = new PageTest(FindingsPage, REVIEWER, {});
    await page.fail(FINDINGS, 429);

    expect(page.text).toContain('Too many requests.');
  });
});
