-- Preserve old signing/history evidence; only new challenges carry a full review.
ALTER TABLE leave_signing_challenges ADD COLUMN review_snapshot JSONB;

-- An employee-wide guard covers VL/SL accounts and invalidates stale MVCC snapshots.
CREATE TABLE employee_leave_absence_guards (
 employee_id UUID PRIMARY KEY REFERENCES employees(id),
 revision BIGINT NOT NULL DEFAULT 0 CHECK(revision>=0)
);
INSERT INTO employee_leave_absence_guards(employee_id) SELECT id FROM employees;
CREATE FUNCTION initialize_employee_leave_absence_guard() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO employee_leave_absence_guards(employee_id) VALUES(NEW.id);
 RETURN NEW;
END $$;
CREATE TRIGGER employee_leave_absence_guard_created AFTER INSERT ON employees
 FOR EACH ROW EXECUTE FUNCTION initialize_employee_leave_absence_guard();
CREATE TRIGGER employee_leave_absence_guard_no_delete BEFORE DELETE ON employee_leave_absence_guards
 FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER employee_leave_absence_guard_no_truncate BEFORE TRUNCATE ON employee_leave_absence_guards
 FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();

-- Never silently change previously finalized evidence to make an upgrade succeed.
DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM leave_applications a JOIN leave_applications b
  ON a.employee_id=b.employee_id AND a.id<b.id
  AND a.status='FINALIZED' AND b.status='FINALIZED'
  AND a.start_date<=b.end_date AND b.start_date<=a.end_date) THEN
  RAISE EXCEPTION 'Existing finalized leave overlaps require HR review before migration' USING ERRCODE='23514';
 END IF;
END $$;
CREATE INDEX leave_finalized_absence ON leave_applications(employee_id,start_date,end_date) WHERE status='FINALIZED';
CREATE FUNCTION prevent_conflicting_leave_absence() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 -- Draft/returned editing and negative outcomes do not reserve absence time.
 IF NEW.status NOT IN ('PENDING_DEPARTMENT_HEAD','PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION','FINALIZED') THEN
  RETURN NEW;
 END IF;
 UPDATE employee_leave_absence_guards SET revision=revision+1 WHERE employee_id=NEW.employee_id;
 IF NOT FOUND THEN RAISE EXCEPTION 'Employee absence guard missing' USING ERRCODE='23514'; END IF;
 IF EXISTS(SELECT 1 FROM leave_applications a WHERE a.employee_id=NEW.employee_id AND a.id<>NEW.id
  AND a.status='FINALIZED' AND a.start_date<=NEW.end_date AND NEW.start_date<=a.end_date) THEN
  RAISE EXCEPTION 'Requested dates conflict with finalized leave; review with HR' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER leave_absence_conflict_guard BEFORE INSERT OR UPDATE ON leave_applications
 FOR EACH ROW EXECUTE FUNCTION prevent_conflicting_leave_absence();
