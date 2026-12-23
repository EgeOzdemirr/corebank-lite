-- When an alert was decided and with what outcome (ADR-0032); both are NULL while it is not. A dismissal counts as a
-- false positive, but not while its sampled review is open and not once it is overturned. The retention job erases a
-- transfer's parties only when every alert that names the transfer is decided (ADR-0030).
CREATE VIEW aml_alert_decision AS
SELECT alert.alert_id,
       CASE
           WHEN examined.case_id IS NOT NULL THEN
               CASE WHEN examined.status = 'CLOSED' THEN examined.proposed_outcome END
           WHEN dismissal.verdict = 'UPHELD' OR (dismissal.verdict IS NULL AND NOT dismissal.sampled) THEN
               'FALSE_POSITIVE'
       END AS outcome,
       CASE
           WHEN examined.case_id IS NOT NULL THEN examined.closed_at
           WHEN dismissal.verdict = 'UPHELD' OR (dismissal.verdict IS NULL AND NOT dismissal.sampled) THEN
               coalesce(dismissal.reviewed_at, dismissal.dismissed_at)
       END AS decided_at
  FROM aml_alert alert
  LEFT JOIN aml_case_alert joined ON joined.alert_id = alert.alert_id
  LEFT JOIN aml_case examined ON examined.case_id = joined.case_id
  LEFT JOIN aml_alert_dismissal dismissal ON dismissal.alert_id = alert.alert_id;
