CREATE TABLE work_schedules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(50) NOT NULL UNIQUE CHECK (btrim(code) <> ''),
    name VARCHAR(150) NOT NULL CHECK (btrim(name) <> ''),
    description VARCHAR(1000),
    schedule_kind VARCHAR(30) NOT NULL CHECK (schedule_kind IN ('STANDARD_OR_FLEXIBLE','COMPRESSED_FOUR_DAY','UNCONFIRMED')),
    approval_reference VARCHAR(200),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_by UUID NOT NULL REFERENCES user_accounts(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (schedule_kind='UNCONFIRMED' OR nullif(btrim(approval_reference),'') IS NOT NULL)
);
CREATE TABLE work_schedule_days (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    schedule_id UUID NOT NULL REFERENCES work_schedules(id),
    day_of_week INTEGER NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    working_minutes INTEGER NOT NULL CHECK (working_minutes BETWEEN 1 AND 1440),
    start_time TIME(0),
    end_time TIME(0),
    UNIQUE (schedule_id, day_of_week),
    CHECK ((start_time IS NULL) = (end_time IS NULL)),
    CHECK (start_time IS NULL OR start_time <> end_time)
);
CREATE TABLE employee_schedule_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID NOT NULL REFERENCES employees(id),
    schedule_id UUID NOT NULL REFERENCES work_schedules(id),
    effective_from DATE NOT NULL,
    effective_to DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_by UUID NOT NULL REFERENCES user_accounts(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (effective_to IS NULL OR effective_to >= effective_from)
);
CREATE INDEX idx_employee_schedule_dates ON employee_schedule_assignments(employee_id,effective_from,effective_to) WHERE active;
CREATE INDEX idx_employee_schedule_schedule ON employee_schedule_assignments(schedule_id);
CREATE TABLE employee_schedule_guard (id INTEGER PRIMARY KEY CHECK(id=1), revision BIGINT NOT NULL);
INSERT INTO employee_schedule_guard VALUES(1,0);
CREATE FUNCTION validate_employee_schedule() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='UPDATE' AND (NEW.employee_id,NEW.schedule_id,NEW.effective_from) IS DISTINCT FROM (OLD.employee_id,OLD.schedule_id,OLD.effective_from) THEN
        RAISE EXCEPTION 'Keep assignment identity and start date; end-date it and add a new assignment' USING ERRCODE='23514';
    END IF;
    -- Synchronizes assignment creation with edits to the schedule and its day details.
    PERFORM 1 FROM work_schedules WHERE id=NEW.schedule_id FOR UPDATE;
    UPDATE employee_schedule_guard SET revision=revision+1 WHERE id=1;
    IF NEW.effective_to < NEW.effective_from THEN RETURN NEW; END IF;
    IF NEW.active AND EXISTS (SELECT 1 FROM employee_schedule_assignments a
        WHERE a.id<>NEW.id AND a.employee_id=NEW.employee_id AND a.active
        AND daterange(a.effective_from,a.effective_to,'[]') && daterange(NEW.effective_from,NEW.effective_to,'[]')) THEN
        RAISE EXCEPTION 'Overlapping employee schedule assignment' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER employee_schedule_validate BEFORE INSERT OR UPDATE ON employee_schedule_assignments
FOR EACH ROW EXECUTE FUNCTION validate_employee_schedule();
CREATE FUNCTION protect_assigned_schedule() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE schedule_uuid UUID;
BEGIN
    IF TG_TABLE_NAME='work_schedule_days' THEN
        IF TG_OP='DELETE' THEN schedule_uuid=OLD.schedule_id; ELSE schedule_uuid=NEW.schedule_id; END IF;
        IF TG_OP='UPDATE' AND NEW.schedule_id<>OLD.schedule_id THEN
            RAISE EXCEPTION 'Schedule day cannot change parent' USING ERRCODE='23514';
        END IF;
        PERFORM 1 FROM work_schedules WHERE id=schedule_uuid FOR UPDATE;
    ELSE
        schedule_uuid=OLD.id;
        IF (NEW.code,NEW.name,NEW.description,NEW.schedule_kind,NEW.approval_reference)
            IS NOT DISTINCT FROM (OLD.code,OLD.name,OLD.description,OLD.schedule_kind,OLD.approval_reference) THEN RETURN NEW; END IF;
    END IF;
    IF EXISTS(SELECT 1 FROM employee_schedule_assignments WHERE schedule_id=schedule_uuid) THEN
        RAISE EXCEPTION 'Assigned schedule definition is frozen; create a successor schedule' USING ERRCODE='23514';
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER schedule_definition_protected BEFORE UPDATE ON work_schedules FOR EACH ROW EXECUTE FUNCTION protect_assigned_schedule();
CREATE TRIGGER schedule_days_protected BEFORE INSERT OR UPDATE OR DELETE ON work_schedule_days FOR EACH ROW EXECUTE FUNCTION protect_assigned_schedule();
CREATE TRIGGER schedules_no_delete BEFORE DELETE ON work_schedules FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER schedules_no_truncate BEFORE TRUNCATE ON work_schedules FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER schedule_days_no_truncate BEFORE TRUNCATE ON work_schedule_days FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER assignments_no_delete BEFORE DELETE ON employee_schedule_assignments FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER assignments_no_truncate BEFORE TRUNCATE ON employee_schedule_assignments FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
