import { AML_URL } from './aml-page';

/** One alert's share of a score; decimals are strings, so no digit changes on the way. */
export interface RiskContribution {
  readonly alertId: string;
  readonly ruleId: string;
  readonly ruleVersion: number;
  readonly weight: string;
  readonly detectedAt: string;
  readonly decay: string;
  readonly contribution: string;
}

export interface RiskScore {
  readonly customerId: string;
  readonly modelVersion: number;
  readonly calculatedAt: string;
  readonly score: string;
  readonly contributions: readonly RiskContribution[];
}

export function riskScoreUrl(customerId: string): string {
  return `${AML_URL}/customers/${customerId}/risk-score`;
}
