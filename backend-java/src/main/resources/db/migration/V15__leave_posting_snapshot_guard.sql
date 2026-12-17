-- Row locks alone do not invalidate an older SERIALIZABLE ledger snapshot.
-- Keep mutable concurrency state separate from immutable accounts and ledger evidence.
CREATE TABLE leave_account_posting_guards (
 leave_account_id UUID PRIMARY KEY REFERENCES leave_accounts(id),
 revision BIGINT NOT NULL DEFAULT 0 CHECK(revision>=0)
);
INSERT INTO leave_account_posting_guards(leave_account_id) SELECT id FROM leave_accounts;

CREATE FUNCTION initialize_leave_posting_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO leave_account_posting_guards(leave_account_id) VALUES(NEW.id);
 RETURN NEW;
END $$;
CREATE TRIGGER leave_posting_guard_created AFTER INSERT ON leave_accounts
 FOR EACH ROW EXECUTE FUNCTION initialize_leave_posting_guard();

CREATE FUNCTION advance_leave_posting_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 UPDATE leave_account_posting_guards SET revision=revision+1 WHERE leave_account_id=NEW.leave_account_id;
 IF NOT FOUND THEN RAISE EXCEPTION 'Leave posting guard missing' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER leave_posting_guard_advanced AFTER INSERT ON leave_transactions
 FOR EACH ROW EXECUTE FUNCTION advance_leave_posting_guard();
