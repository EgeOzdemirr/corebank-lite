-- The account list (newest first) for account administrators and for one customer. The customer index leads with
-- customer_id, so it also serves every lookup the old single-column index served.
CREATE INDEX account_opened_ix ON account (opened_at DESC, id DESC);
CREATE INDEX account_customer_opened_ix ON account (customer_id, opened_at DESC, id DESC);
DROP INDEX account_customer_id_ix;
