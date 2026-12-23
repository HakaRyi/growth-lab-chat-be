-- Planning permits a zero-length range; reject only an end before the start.
ALTER TABLE sprints DROP CONSTRAINT ck_sprints_planned_dates;
ALTER TABLE sprints ADD CONSTRAINT ck_sprints_planned_dates
    CHECK (planned_start_at IS NULL OR planned_end_at IS NULL OR planned_end_at >= planned_start_at);
