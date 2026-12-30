/** What the ITGC API answers (ADR-0033); the panel only reads it. */
export const CONTROLS_URL = '/api/v1/itgc/controls';
export const CONTROL_RUNS_URL = '/api/v1/itgc/control-runs';
export const FINDINGS_URL = '/api/v1/itgc/findings';

/** The most runs the API gives at once: a control's last 25 days at four runs a day. */
export const RUNS_SHOWN = 100;

export interface AuditPeriod {
  readonly version: number;
  readonly startsOn: string;
  readonly startsAt: string;
  readonly rationale: string;
}

export interface Pause {
  readonly from: string;
  readonly to: string;
  readonly seconds: number;
}

/** How regularly a control ran; `observedFrom` is the period's start, or the control's first run if that was later. */
export interface Continuity {
  readonly observedFrom: string;
  readonly runs: number;
  readonly runsWithoutVerdict: number;
  /** Among those without a verdict. */
  readonly runsWithNothingToTest: number;
  readonly verdictsOnEmptyPopulation: number;
  readonly missedRuns: number;
  readonly longestPause: Pause;
  readonly longestWithoutVerdict: Pause;
}

/** The reason of a run whose source was read and held nothing to test. */
export const NOTHING_TO_TEST = 'NOTHING_TO_TEST';

export type ControlOutcome = 'EFFECTIVE' | 'NOT_EFFECTIVE' | 'SOURCE_UNAVAILABLE';

export interface EarlierCounts {
  readonly populationSize: number;
  readonly findingCount: number;
  readonly acceptedFindingCount: number;
}

export interface ControlRunSummary {
  readonly id: string;
  readonly controlId: string;
  readonly controlVersion: number;
  readonly basis: string;
  readonly period: AuditPeriod | null;
  readonly outcome: ControlOutcome;
  readonly unavailableReason: string | null;
  /** EFFECTIVE although nothing was tested, from before that was no verdict. */
  readonly verdictOnEmptyPopulation: boolean;
  readonly populationSize: number;
  readonly findingCount: number;
  readonly acceptedFindingCount: number;
  readonly beforePeriod: EarlierCounts;
  readonly startedAt: string;
  readonly finishedAt: string;
}

/** Both are null for a control that has never run. */
export interface Control {
  readonly controlId: string;
  readonly title: string;
  readonly controlVersion: number;
  readonly basis: string;
  readonly expectedIntervalSeconds: number;
  readonly latestRun: ControlRunSummary | null;
  readonly continuity: Continuity | null;
}

export interface ControlOverview {
  readonly period: AuditPeriod;
  readonly controls: readonly Control[];
}

export interface FoundBreach {
  readonly code: string;
  readonly subjectId: string;
  readonly subjectName: string;
  readonly matter: string;
  readonly riskAcceptanceId: string | null;
}

export interface ExaminedItem {
  readonly subjectId: string;
  readonly subjectName: string;
  readonly facts: Readonly<Record<string, string>>;
}

export interface EvidenceLine extends ExaminedItem {
  readonly kind: string;
}

/** Population and sample are null when the source could not be read at all. */
export interface ControlRun {
  readonly id: string;
  readonly controlId: string;
  readonly controlVersion: number;
  readonly basis: string;
  readonly period: AuditPeriod | null;
  readonly outcome: ControlOutcome;
  readonly unavailableReason: string | null;
  readonly verdictOnEmptyPopulation: boolean;
  readonly population: { readonly size: number; readonly sha256: string } | null;
  readonly sample: { readonly seed: string; readonly items: readonly ExaminedItem[] } | null;
  readonly findings: readonly FoundBreach[];
  readonly beforePeriod: EarlierCounts & { readonly findings: readonly FoundBreach[] };
  readonly unavailableTests: readonly { readonly test: string; readonly reason: string }[];
  readonly evidence: readonly EvidenceLine[];
  readonly startedAt: string;
  readonly finishedAt: string;
}

export const FINDING_STATES = ['OPEN', 'RISK_ACCEPTED', 'RESOLVED'] as const;
export type FindingState = (typeof FINDING_STATES)[number];

export interface TrackedFinding {
  readonly controlId: string;
  readonly code: string;
  readonly subjectId: string;
  readonly subjectName: string;
  readonly matter: string;
  readonly state: FindingState;
  readonly beforePeriod: boolean;
  readonly riskAcceptanceId: string | null;
  readonly firstFoundAt: string;
  readonly lastFoundAt: string;
  readonly resolvedAt: string | null;
}

const MILLISECONDS_PER_SECOND = 1000;

/** From the run that found it to the first run that no longer did; an open finding has no such time. */
export function secondsToResolve(finding: TrackedFinding): number | undefined {
  return finding.resolvedAt === null
    ? undefined
    : (Date.parse(finding.resolvedAt) - Date.parse(finding.firstFoundAt)) / MILLISECONDS_PER_SECOND;
}
