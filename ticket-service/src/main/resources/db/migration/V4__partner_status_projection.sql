-- P3 : le statut du partenaire, projete localement, est la seule barriere.
CREATE TABLE IF NOT EXISTS partner_status_projection (
    partner_id VARCHAR(60) PRIMARY KEY,
    owner_user_id VARCHAR(120) NOT NULL,
    status VARCHAR(40) NOT NULL,
    last_event_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_partner_status_projection_owner ON partner_status_projection (owner_user_id);
CREATE INDEX IF NOT EXISTS idx_partner_status_projection_status ON partner_status_projection (status);
