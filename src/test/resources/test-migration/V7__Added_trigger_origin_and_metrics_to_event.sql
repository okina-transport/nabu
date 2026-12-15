ALTER TABLE event ADD COLUMN trigger_origin varchar(32), ADD COLUMN metrics text;
CREATE INDEX i_event_correlation_id ON event (correlation_id);
CREATE INDEX i_event_action_referential_time ON event (action, referential, event_time);
