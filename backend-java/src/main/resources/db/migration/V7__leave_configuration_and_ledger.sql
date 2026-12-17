ALTER TABLE signing_authorities ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- Refuse an upgrade with ambiguous legacy assignments; never silently choose a person.
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM signing_authorities a JOIN signing_authorities b ON a.id < b.id
        AND a.authority_type = b.authority_type AND a.department_id IS NOT DISTINCT FROM b.department_id
        AND a.active AND b.active
        AND daterange(a.effective_from,a.effective_to,'[]') && daterange(b.effective_from,b.effective_to,'[]')) THEN
        RAISE EXCEPTION 'Resolve overlapping existing signing authorities before upgrading' USING ERRCODE = '23514';
    END IF;
END $$;

-- A persisted guard serializes overlap checks, including direct SQL writers.
-- Updating it also forces a serialization failure for stale repeatable-read writers.
CREATE TABLE signing_authority_guard (id INTEGER PRIMARY KEY CHECK (id = 1), revision BIGINT NOT NULL);
INSERT INTO signing_authority_guard VALUES (1, 0);
CREATE FUNCTION validate_signing_authority_scope() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    -- Preserve the existing named CHECK constraint for malformed date ranges.
    IF NEW.effective_to < NEW.effective_from THEN RETURN NEW; END IF;
    UPDATE signing_authority_guard SET revision = revision + 1 WHERE id = 1;
    IF NEW.active AND EXISTS (
        SELECT 1 FROM signing_authorities a WHERE a.id <> NEW.id AND a.active
        AND a.authority_type = NEW.authority_type
        AND a.department_id IS NOT DISTINCT FROM NEW.department_id
        AND daterange(a.effective_from, a.effective_to, '[]') && daterange(NEW.effective_from, NEW.effective_to, '[]')
    ) THEN
        RAISE EXCEPTION 'Overlapping authority assignment for this scope' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER signing_authority_no_overlap BEFORE INSERT OR UPDATE ON signing_authorities
FOR EACH ROW EXECUTE FUNCTION validate_signing_authority_scope();

CREATE FUNCTION reject_foundation_history_mutation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Historical foundation records cannot be modified or removed' USING ERRCODE = '23514';
END;
$$;
CREATE TRIGGER signing_authority_no_delete BEFORE DELETE ON signing_authorities
FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER signing_authority_no_truncate BEFORE TRUNCATE ON signing_authorities
FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();

CREATE TABLE leave_types (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(30) NOT NULL UNIQUE CHECK (code ~ '^[A-Z][A-Z0-9_]{0,29}$'),
    name VARCHAR(150) NOT NULL CHECK (btrim(name) <> ''),
    description VARCHAR(1000),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    credit_based BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO leave_types (code, name) VALUES ('VL', 'Vacation Leave'), ('SL', 'Sick Leave');

CREATE TABLE leave_accounts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL REFERENCES employees(id),
    leave_type_id UUID NOT NULL REFERENCES leave_types(id),
    opening_balance NUMERIC(14,3) NOT NULL CHECK (opening_balance >= 0 AND opening_balance <> 'NaN'::numeric),
    opening_as_of DATE NOT NULL,
    verified_by UUID NOT NULL REFERENCES user_accounts(id),
    verified_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_leave_account_employee_type UNIQUE (employee_id, leave_type_id)
);
CREATE INDEX idx_leave_account_type ON leave_accounts(leave_type_id);
CREATE INDEX idx_leave_account_verifier ON leave_accounts(verified_by);
CREATE TRIGGER leave_account_immutable BEFORE UPDATE OR DELETE ON leave_accounts
FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER leave_account_no_truncate BEFORE TRUNCATE ON leave_accounts
FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();

CREATE TABLE leave_transactions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    leave_account_id UUID NOT NULL REFERENCES leave_accounts(id),
    transaction_type VARCHAR(30) NOT NULL CHECK (transaction_type IN
        ('OPENING_BALANCE','ACCRUAL','DEDUCTION','ADJUSTMENT_CREDIT','ADJUSTMENT_DEBIT')),
    amount NUMERIC(14,3) NOT NULL CHECK (amount >= 0 AND amount <> 'NaN'::numeric),
    effective_date DATE NOT NULL,
    source VARCHAR(50) NOT NULL CHECK (btrim(source) <> ''),
    reference VARCHAR(150) NOT NULL CHECK (btrim(reference) <> ''),
    created_by UUID NOT NULL REFERENCES user_accounts(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    remarks VARCHAR(1000),
    compensates_id UUID REFERENCES leave_transactions(id),
    CONSTRAINT ck_leave_transaction_positive CHECK (transaction_type = 'OPENING_BALANCE' OR amount > 0),
    CONSTRAINT uq_leave_transaction_reference UNIQUE (leave_account_id, source, reference)
);
CREATE UNIQUE INDEX uq_leave_opening ON leave_transactions(leave_account_id) WHERE transaction_type = 'OPENING_BALANCE';
CREATE INDEX idx_leave_transaction_effective ON leave_transactions(leave_account_id, effective_date, created_at);
CREATE INDEX idx_leave_transaction_creator ON leave_transactions(created_by);
CREATE INDEX idx_leave_transaction_compensates ON leave_transactions(compensates_id);
CREATE TRIGGER leave_transaction_immutable BEFORE UPDATE OR DELETE ON leave_transactions
FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER leave_transaction_no_truncate BEFORE TRUNCATE ON leave_transactions
FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();

CREATE FUNCTION validate_leave_transaction() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE account leave_accounts; original leave_transactions;
BEGIN
    SELECT * INTO STRICT account FROM leave_accounts WHERE id = NEW.leave_account_id FOR UPDATE;
    IF NEW.effective_date < account.opening_as_of THEN
        RAISE EXCEPTION 'Transaction predates verified opening' USING ERRCODE = '23514';
    END IF;
    IF NEW.transaction_type = 'OPENING_BALANCE' AND
        (NEW.amount <> account.opening_balance OR NEW.effective_date <> account.opening_as_of OR NEW.created_by <> account.verified_by) THEN
        RAISE EXCEPTION 'Opening transaction does not match verified account' USING ERRCODE = '23514';
    END IF;
    IF NEW.compensates_id IS NOT NULL THEN
        SELECT * INTO STRICT original FROM leave_transactions WHERE id = NEW.compensates_id;
        IF original.leave_account_id <> NEW.leave_account_id OR NEW.transaction_type NOT IN ('ADJUSTMENT_CREDIT','ADJUSTMENT_DEBIT')
            OR NEW.effective_date < original.effective_date
            OR (NEW.transaction_type = 'ADJUSTMENT_CREDIT' AND original.transaction_type NOT IN ('DEDUCTION','ADJUSTMENT_DEBIT'))
            OR (NEW.transaction_type = 'ADJUSTMENT_DEBIT' AND original.transaction_type NOT IN ('OPENING_BALANCE','ACCRUAL','ADJUSTMENT_CREDIT')) THEN
            RAISE EXCEPTION 'Invalid compensating transaction' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER leave_transaction_validate BEFORE INSERT ON leave_transactions
FOR EACH ROW EXECUTE FUNCTION validate_leave_transaction();

-- A verified account must commit with exactly one matching opening transaction.
CREATE FUNCTION require_leave_opening() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM leave_transactions WHERE leave_account_id = NEW.id AND transaction_type = 'OPENING_BALANCE') THEN
        RAISE EXCEPTION 'Verified leave account requires opening transaction' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE CONSTRAINT TRIGGER leave_account_requires_opening AFTER INSERT ON leave_accounts
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_leave_opening();
