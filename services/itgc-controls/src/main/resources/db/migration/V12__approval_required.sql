-- Whether a transfer needed a checker, as transfer-service decided it, and by which version of its thresholds. Null if the
-- event does not say, as those from before the fields: ITGC-APP-01 has no answer for such a transfer without a checker.
ALTER TABLE tested_transfer_decision ADD COLUMN approval_required BOOLEAN;
ALTER TABLE tested_transfer_decision ADD COLUMN approval_policy_version INTEGER CHECK (approval_policy_version > 0);
