-- Les comptes en attente de suppression, ou effaces.
--
-- Projection locale, alimentee par les trois evenements de cycle de vie du
-- compte. Meme raison que dans les quatre autres services : le masquage doit se
-- faire *par personne*, parce qu'un jeton d'acces reste valide jusqu'a trente
-- minutes apres la desactivation et que la personne peut encore creer une
-- sortie ou s'inscrire dans cet intervalle.
--
-- Ici `masked` reste TRUE a l'effacement : contrairement aux commentaires et
-- aux messages, une sortie n'appartient pas a la conversation des autres. Les
-- sorties a venir sont annulees, les sorties passees restent lisibles mais leur
-- organisateur est anonymise par user-service, et la personne ne doit plus
-- apparaitre dans aucune liste de participants.
CREATE TABLE IF NOT EXISTS event_deactivated_owners (
    user_id VARCHAR(120) PRIMARY KEY,
    masked BOOLEAN NOT NULL DEFAULT TRUE,
    erased BOOLEAN NOT NULL DEFAULT FALSE,
    last_event_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_event_deactivated_owners_masked
    ON event_deactivated_owners(user_id, masked);
