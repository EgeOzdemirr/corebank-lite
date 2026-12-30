import {
  AuditPeriod,
  Control,
  ControlOverview,
  ControlRun,
  ControlRunSummary,
  FoundBreach,
  TrackedFinding,
} from '../control';

export const RUN_ID = 'c1111111-0000-4000-8000-000000000001';

const PERIOD: AuditPeriod = {
  version: 1,
  startsOn: '2026-12-09',
  startsAt: '2026-12-08T21:00:00Z',
  rationale: 'the first full day of the required checks',
};

export function runSummary(overrides: Partial<ControlRunSummary> = {}): ControlRunSummary {
  return {
    id: RUN_ID,
    controlId: 'ITGC-SOD-01',
    controlVersion: 1,
    basis: 'sod-matrix v2',
    period: PERIOD,
    outcome: 'NOT_EFFECTIVE',
    unavailableReason: null,
    verdictOnEmptyPopulation: false,
    populationSize: 21,
    findingCount: 3,
    acceptedFindingCount: 1,
    beforePeriod: { populationSize: 5, findingCount: 4, acceptedFindingCount: 3 },
    startedAt: '2026-12-24T06:00:00Z',
    finishedAt: '2026-12-24T06:00:03Z',
    ...overrides,
  };
}

export function control(overrides: Partial<Control> = {}): Control {
  return {
    controlId: 'ITGC-SOD-01',
    title: 'Roles that must not meet are held apart',
    controlVersion: 1,
    basis: 'sod-matrix v2',
    expectedIntervalSeconds: 21600,
    latestRun: runSummary(),
    continuity: {
      observedFrom: '2026-12-24T06:00:00Z',
      runs: 5,
      runsWithoutVerdict: 1,
      runsWithNothingToTest: 0,
      verdictsOnEmptyPopulation: 0,
      missedRuns: 3,
      longestPause: { from: '2026-12-24T06:00:00Z', to: '2026-12-25T06:00:00Z', seconds: 86400 },
      longestWithoutVerdict: {
        from: '2026-12-24T06:00:00Z',
        to: '2026-12-25T10:00:00Z',
        seconds: 100800,
      },
    },
    ...overrides,
  };
}

export function overview(...controls: Control[]): ControlOverview {
  return { period: PERIOD, controls };
}

export function breach(overrides: Partial<FoundBreach> = {}): FoundBreach {
  return {
    code: 'CONFLICTING_ROLES',
    subjectId: 'id-1',
    subjectName: 'login1',
    matter: 'AML_ANALYST + AML_SUPERVISOR',
    riskAcceptanceId: null,
    ...overrides,
  };
}

export function run(overrides: Partial<ControlRun> = {}): ControlRun {
  return {
    id: RUN_ID,
    controlId: 'ITGC-SOD-01',
    controlVersion: 1,
    basis: 'sod-matrix v2',
    period: PERIOD,
    outcome: 'NOT_EFFECTIVE',
    unavailableReason: null,
    verdictOnEmptyPopulation: false,
    population: { size: 21, sha256: 'ab12' },
    sample: {
      seed: '5eed',
      items: [{ subjectId: 'id-2', subjectName: 'login2', facts: { kind: 'PERSON' } }],
    },
    findings: [breach()],
    beforePeriod: { populationSize: 0, findingCount: 0, acceptedFindingCount: 0, findings: [] },
    unavailableTests: [],
    evidence: [],
    startedAt: '2026-12-24T06:00:00Z',
    finishedAt: '2026-12-24T06:00:03Z',
    ...overrides,
  };
}

export function finding(overrides: Partial<TrackedFinding> = {}): TrackedFinding {
  return {
    controlId: 'ITGC-AR-01',
    code: 'UNUSED_ACCOUNT',
    subjectId: 'id-1',
    subjectName: 'login1',
    matter: 'no login for 60d',
    state: 'OPEN',
    beforePeriod: false,
    riskAcceptanceId: null,
    firstFoundAt: '2026-12-24T06:00:00Z',
    lastFoundAt: '2026-12-25T06:00:00Z',
    resolvedAt: null,
    ...overrides,
  };
}
