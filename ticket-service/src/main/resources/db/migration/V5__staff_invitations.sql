-- P4b : la recherche d'un compte par adresse e-mail est limitee.
-- Sans cette limite, un partenaire pourrait essayer des adresses en serie pour
-- savoir lesquelles ont un compte YeYamo. L'adresse n'est jamais stockee ici.
CREATE TABLE IF NOT EXISTS staff_lookup_attempts (
    id UUID PRIMARY KEY,
    partner_id VARCHAR(60) NOT NULL,
    attempted_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_staff_lookup_partner_time
    ON staff_lookup_attempts (partner_id, attempted_at);
