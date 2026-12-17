-- Keep V8/V9 checksums intact. Existing historical assignments remain usable.
CREATE FUNCTION prevent_inactive_schedule_expansion() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE schedule_active BOOLEAN;
BEGIN
    SELECT active INTO schedule_active FROM work_schedules WHERE id=NEW.schedule_id FOR UPDATE;
    IF schedule_active IS FALSE THEN
        IF TG_OP='INSERT' THEN
            RAISE EXCEPTION 'New assignments require an active schedule' USING ERRCODE='23514';
        ELSIF NEW.active AND (NOT OLD.active OR
            (OLD.effective_to IS NOT NULL AND (NEW.effective_to IS NULL OR NEW.effective_to>OLD.effective_to))) THEN
            RAISE EXCEPTION 'Cannot extend or reactivate an inactive schedule assignment' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER assignment_active_schedule_guard BEFORE INSERT OR UPDATE ON employee_schedule_assignments
FOR EACH ROW EXECUTE FUNCTION prevent_inactive_schedule_expansion();
