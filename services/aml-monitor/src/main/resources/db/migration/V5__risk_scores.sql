-- Customer risk scores (ADR-0028, decision K20). Identifiers, weights and numbers only: no name or IBAN.

-- Which customer each account belongs to, from the accounts' openings. An account never changes its customer, so a
-- row is never changed or removed.
CREATE TABLE aml_account (
    account_id  UUID        PRIMARY KEY,
    customer_id UUID        NOT NULL,
    opened_at   TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX aml_account_customer_ix ON aml_account (customer_id);

CREATE TRIGGER aml_account_append_only_tg BEFORE UPDATE OR DELETE ON aml_account
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER aml_account_no_truncate_tg BEFORE TRUNCATE ON aml_account
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();

-- Every risk score model version the service has run with (aml-rules.yml): a stored score names one, and a version
-- keeps its half-life for good.
CREATE TABLE risk_score_model (
    version       INTEGER     PRIMARY KEY CHECK (version > 0),
    half_life     INTERVAL    NOT NULL CHECK (half_life > INTERVAL '0'),
    registered_at TIMESTAMPTZ NOT NULL
);

CREATE TRIGGER risk_score_model_append_only_tg BEFORE UPDATE OR DELETE ON risk_score_model
    FOR EACH ROW EXECUTE FUNCTION aml_alert_is_append_only();
CREATE TRIGGER risk_score_model_no_truncate_tg BEFORE TRUNCATE ON risk_score_model
    FOR EACH STATEMENT EXECUTE FUNCTION aml_alert_is_append_only();

-- Each customer's latest score, replaced on every run of the score job: a score decays with time, so only the latest
-- calculation is meaningful. Its breakdown says which alert added how much, so the score can be explained and
-- recomputed from the alerts, which are kept for good.
CREATE TABLE customer_risk_score (
    customer_id   UUID           PRIMARY KEY,
    model_version INTEGER        NOT NULL REFERENCES risk_score_model (version),
    score         NUMERIC(12, 2) NOT NULL CHECK (score >= 0),
    alerts        INTEGER        NOT NULL CHECK (alerts > 0),
    calculated_at TIMESTAMPTZ    NOT NULL
);

CREATE INDEX customer_risk_score_ix ON customer_risk_score (score DESC);

CREATE TABLE customer_risk_contribution (
    customer_id  UUID           NOT NULL REFERENCES customer_risk_score (customer_id) ON DELETE CASCADE,
    alert_id     UUID           NOT NULL REFERENCES aml_alert (alert_id),
    position     INTEGER        NOT NULL CHECK (position >= 0),
    rule_id      TEXT           NOT NULL,
    rule_version INTEGER        NOT NULL,
    weight       NUMERIC(8, 2)  NOT NULL CHECK (weight > 0),
    detected_at  TIMESTAMPTZ    NOT NULL,
    decay        NUMERIC(7, 6)  NOT NULL CHECK (decay >= 0 AND decay <= 1),
    contribution NUMERIC(12, 4) NOT NULL CHECK (contribution >= 0),
    PRIMARY KEY (customer_id, alert_id),
    CONSTRAINT customer_risk_contribution_position_uk UNIQUE (customer_id, position),
    CONSTRAINT customer_risk_contribution_rule_version_fk FOREIGN KEY (rule_id, rule_version)
        REFERENCES rule_version (rule_id, version)
);
