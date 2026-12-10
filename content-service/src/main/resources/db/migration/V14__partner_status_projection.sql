-- C5 K1.3 : le statut du partenaire, projete localement.
--
-- Un compte partenaire dont le dossier n'est pas APPROVED ne cree rien : ni
-- publication, ni story. Le role `PARTNER` du jeton ne peut pas servir de
-- barriere -- il n'est jamais RETIRE, donc il ne dit rien de ce qu'un partenaire
-- a le droit de faire aujourd'hui.
--
-- Une projection, et non un appel a partner-service a chaque POST : la creation
-- ne doit pas dependre de la disponibilite d'un autre service, ni payer un
-- aller-retour reseau par requete. C'est le meme choix, la meme table et le meme
-- consommateur que event-service (V12), ticket-service, booking-service,
-- catalog-service et commerce-service.
--
-- Nouvelle migration : aucune migration appliquee n'est modifiee, rien n'est
-- supprime, et elle est rejouable (IF NOT EXISTS).
CREATE TABLE IF NOT EXISTS partner_status_projection (
    partner_id UUID PRIMARY KEY,
    owner_user_id VARCHAR(120) NOT NULL,
    status VARCHAR(40) NOT NULL,
    last_event_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_partner_status_projection_owner ON partner_status_projection (owner_user_id);
CREATE INDEX IF NOT EXISTS idx_partner_status_projection_status ON partner_status_projection (status);
