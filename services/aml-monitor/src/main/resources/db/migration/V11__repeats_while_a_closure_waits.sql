-- Repeats of a match a case already examines join it while its closure waits (ADR-0032): a customer paid every day
-- by a listed name could otherwise never have a case closed. The case stays in PENDING_CLOSURE, exactly as it was
-- proposed, and nothing but such repeats is added to it.
CREATE OR REPLACE FUNCTION aml_case_change_is_allowed() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'aml_case rows are never removed; % is not allowed', TG_OP;
    END IF;
    IF ROW(NEW.case_id, NEW.account_id, NEW.opened_by, NEW.opened_at)
       IS DISTINCT FROM ROW(OLD.case_id, OLD.account_id, OLD.opened_by, OLD.opened_at)
        OR NEW.version <> OLD.version + 1 THEN
        RAISE EXCEPTION 'an aml_case keeps its origin and counts its steps';
    END IF;
    IF (OLD.status, NEW.status) NOT IN (('OPEN', 'OPEN'), ('OPEN', 'UNDER_REVIEW'), ('UNDER_REVIEW', 'UNDER_REVIEW'),
                                        ('UNDER_REVIEW', 'PENDING_CLOSURE'), ('PENDING_CLOSURE', 'UNDER_REVIEW'),
                                        ('PENDING_CLOSURE', 'PENDING_CLOSURE'), ('PENDING_CLOSURE', 'CLOSED')) THEN
        RAISE EXCEPTION 'aml_case cannot go from % to %', OLD.status, NEW.status;
    END IF;
    IF OLD.status = 'PENDING_CLOSURE' AND NEW.status <> 'UNDER_REVIEW'
        AND ROW(NEW.assigned_to, NEW.proposed_outcome, NEW.proposed_reason, NEW.proposed_by, NEW.proposed_at)
            IS DISTINCT FROM ROW(OLD.assigned_to, OLD.proposed_outcome, OLD.proposed_reason, OLD.proposed_by,
                OLD.proposed_at) THEN
        RAISE EXCEPTION 'a proposed closure stays as it was proposed';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- A case is updated before its step is written, so the case below is already in the state after the step.
CREATE OR REPLACE FUNCTION aml_case_step_is_allowed() RETURNS trigger AS $$
BEGIN
    IF NEW.action IN ('CLOSURE_RETURNED', 'CLOSED')
        AND EXISTS (SELECT 1 FROM aml_case_step
                     WHERE case_id = NEW.case_id AND actor = NEW.actor
                       AND action NOT IN ('REPEATS_COLLECTED', 'CLOSURE_RETURNED', 'CLOSED')) THEN
        RAISE EXCEPTION 'a closure is decided by someone who has not worked on the case';
    END IF;
    IF NEW.action NOT IN ('CLOSURE_PROPOSED', 'REPEATS_COLLECTED')
        AND EXISTS (SELECT 1 FROM aml_case WHERE case_id = NEW.case_id AND status = 'PENDING_CLOSURE') THEN
        RAISE EXCEPTION 'only repeats join a case while its closure waits';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
