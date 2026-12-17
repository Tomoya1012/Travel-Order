CREATE TABLE official_calendar_days (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    calendar_date DATE NOT NULL,
    name VARCHAR(200) NOT NULL CHECK(btrim(name)<>''),
    day_type VARCHAR(30) NOT NULL CHECK(day_type IN ('REGULAR_HOLIDAY','SPECIAL_NON_WORKING_DAY','LOCAL_HOLIDAY','OTHER_NON_WORKING_DAY')),
    scope VARCHAR(20) NOT NULL CHECK(scope IN ('NATIONAL','LGU')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    announced_on DATE,
    source_reference VARCHAR(200) NOT NULL CHECK(btrim(source_reference)<>''),
    remarks VARCHAR(1000),
    version BIGINT NOT NULL DEFAULT 0,
    created_by UUID NOT NULL REFERENCES user_accounts(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX uq_active_calendar_scope_date ON official_calendar_days(calendar_date,scope) WHERE active;
CREATE INDEX idx_calendar_range ON official_calendar_days(calendar_date) WHERE active;
CREATE TRIGGER calendar_no_delete BEFORE DELETE ON official_calendar_days FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER calendar_no_truncate BEFORE TRUNCATE ON official_calendar_days FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
-- No real holiday dates are seeded. The LGU verifies and maintains its official calendar.
