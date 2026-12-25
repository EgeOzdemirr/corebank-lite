-- Who decides on whose access (ADR-0033): the control reviewers on everybody but themselves, information security on the
-- control reviewers, so that no two reviewers can vouch for each other. This replaces the trigger's function of V6,
-- which keeps refusing a decision on one's own access. The decisions made before stay as they are; two people who
-- approved each other then are a finding of ITGC-AR-01.
CREATE OR REPLACE FUNCTION itgc_access_decision_is_somebody_elses() RETURNS trigger AS $$
DECLARE
    reviewer_employee   VARCHAR;
    reviewer_roles      VARCHAR[];
    is_control_reviewer BOOLEAN;
BEGIN
    SELECT employee_id, string_to_array(realm_roles, ' ') INTO reviewer_employee, reviewer_roles
        FROM itgc_access_review_account WHERE review_id = NEW.review_id AND account_id = NEW.decided_by;
    IF reviewer_employee IS NULL THEN
        RAISE EXCEPTION 'who decides on access must be an employee in the same review';
    END IF;
    IF EXISTS (SELECT 1 FROM itgc_access_review_account
               WHERE review_id = NEW.review_id AND account_id = NEW.account_id AND employee_id = reviewer_employee) THEN
        RAISE EXCEPTION 'nobody decides on their own access';
    END IF;
    is_control_reviewer := 'ITGC_REVIEWER' = ANY (reviewer_roles);
    IF EXISTS (SELECT 1 FROM itgc_access_review_account
               WHERE review_id = NEW.review_id AND account_id = NEW.account_id
                 AND 'ITGC_REVIEWER' = ANY (string_to_array(realm_roles, ' '))) THEN
        IF is_control_reviewer OR NOT 'INFOSEC_OFFICER' = ANY (reviewer_roles) THEN
            RAISE EXCEPTION 'a control reviewer''s access needs an independent approval';
        END IF;
    ELSIF NOT is_control_reviewer THEN
        RAISE EXCEPTION 'this access is for a control reviewer to decide on';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
