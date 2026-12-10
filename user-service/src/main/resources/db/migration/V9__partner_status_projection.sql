-- C5 K2.1 : le statut du partenaire, projete localement.
--
-- Sert UNIQUEMENT a repondre `certified` dans les reponses d'identite publique :
-- un partenaire APPROVED porte un badge de certification partout ou son nom
-- s'affiche. La source de verite reste partner-service ; ceci n'en est qu'une
-- copie, alimentee par Kafka.
--
-- Une projection, et non un appel a partner-service : l'identite des auteurs est
-- resolue par LOT (le fil en demande jusqu'a cinquante d'un coup). Un appel par
-- auteur, ou meme un appel par lot, ferait dependre l'affichage du fil de la
-- disponibilite d'un autre service.
--
-- Meme table, meme consommateur et meme forme d'evenement que event-service
-- (V12), content-service (V14), ticket-service, booking-service,
-- catalog-service et commerce-service.
--
-- Nouvelle migration : aucune migration appliquee n'est modifiee, rien n'est
-- supprime, et elle est rejouable.
CREATE TABLE IF NOT EXISTS partner_status_projection (
    partner_id UUID PRIMARY KEY,
    owner_user_id VARCHAR(120) NOT NULL,
    status VARCHAR(40) NOT NULL,
    last_event_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_partner_status_projection_owner ON partner_status_projection (owner_user_id);
CREATE INDEX IF NOT EXISTS idx_partner_status_projection_status ON partner_status_projection (status);
