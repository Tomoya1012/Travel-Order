-- Additive React API support. V1-V20 remain checksum-stable.
ALTER TABLE employees ADD COLUMN separation_date DATE;
INSERT INTO leave_types (code, name, description, active, credit_based)
VALUES ('WL', 'Wellness Leave', 'CSC MC No. 01, s. 2026; available from 2026-01-01, confidential and non-cumulative.', TRUE, FALSE)
ON CONFLICT (code) DO NOTHING;

CREATE TABLE leave_monthly_batch_posts (
    employee_id UUID NOT NULL REFERENCES employees(id),
    period_ym CHAR(7) NOT NULL CHECK (period_ym ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    request_hash VARCHAR(64) NOT NULL CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    posted_by UUID NOT NULL REFERENCES user_accounts(id),
    posted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    result_json JSONB NOT NULL CHECK (jsonb_typeof(result_json)='object'),
    PRIMARY KEY (employee_id, period_ym)
);
CREATE TRIGGER leave_monthly_batch_posts_immutable BEFORE UPDATE OR DELETE ON leave_monthly_batch_posts
FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER leave_monthly_batch_posts_no_truncate BEFORE TRUNCATE ON leave_monthly_batch_posts
FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();

CREATE TABLE leave_application_cancellations (
    application_id UUID PRIMARY KEY REFERENCES leave_applications(id),
    actor_id UUID NOT NULL REFERENCES user_accounts(id),
    cancelled_at TIMESTAMPTZ NOT NULL,
    remarks VARCHAR(1000) NOT NULL CHECK (length(btrim(remarks)) BETWEEN 1 AND 1000),
    reversal_transaction_id UUID NOT NULL UNIQUE REFERENCES leave_transactions(id)
);
CREATE FUNCTION validate_leave_application_cancellation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM leave_applications a
        JOIN leave_hr_certifications h ON h.application_id=a.id
        JOIN leave_transactions t ON t.id=h.transaction_id
        WHERE a.id=NEW.application_id AND a.status='FINALIZED'
          AND t.transaction_type='DEDUCTION' AND t.leave_account_id IS NOT NULL
          AND EXISTS (SELECT 1 FROM leave_transactions r WHERE r.id=NEW.reversal_transaction_id
            AND r.leave_account_id=t.leave_account_id AND r.transaction_type='ADJUSTMENT_CREDIT'
            AND r.compensates_id=t.id AND r.created_by=NEW.actor_id)
    ) THEN RAISE EXCEPTION 'Cancellation requires a finalized application and matching ledger reversal' USING ERRCODE='23514'; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER leave_application_cancellation_valid BEFORE INSERT ON leave_application_cancellations
FOR EACH ROW EXECUTE FUNCTION validate_leave_application_cancellation();
CREATE TRIGGER leave_application_cancellation_immutable BEFORE UPDATE OR DELETE ON leave_application_cancellations
FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER leave_application_cancellation_no_truncate BEFORE TRUNCATE ON leave_application_cancellations
FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
