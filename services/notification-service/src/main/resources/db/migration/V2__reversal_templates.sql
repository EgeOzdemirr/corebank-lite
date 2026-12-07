-- notification-service (ADR-0016): holders are told of a completed reversal, the sender that the money came back and
-- the beneficiary that it was taken back. The template check of V1 names the allowed templates, so it is replaced.
ALTER TABLE notification DROP CONSTRAINT notification_template_check;

ALTER TABLE notification ADD CONSTRAINT notification_template_check CHECK (template IN (
    'TRANSFER_SENT', 'TRANSFER_RECEIVED', 'TRANSFER_FAILED', 'TRANSFER_REVERSAL_CREDITED', 'TRANSFER_REVERSAL_DEBITED'));
