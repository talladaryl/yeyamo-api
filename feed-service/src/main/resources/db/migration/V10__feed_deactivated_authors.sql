-- Les auteurs dont le compte est en attente de suppression, ou efface.
--
-- Projection locale, alimentee par les trois evenements de cycle de vie du
-- compte. Elle existe pour la meme raison que dans content-service : le
-- masquage doit se faire *par auteur*, parce qu'un jeton d'acces reste valide
-- jusqu'a trente minutes apres la desactivation et que l'auteur peut encore
-- publier -- la projection de sa nouvelle publication arriverait alors apres
-- l'evenement de desactivation.
--
-- `masked` dit si le contenu est actuellement cache ; la ligne, elle, reste en
-- place apres une reactivation pour conserver `last_event_at`, qui permet
-- d'ecarter un evenement arrive en retard. `erased` rend user.deleted
-- absorbant.
CREATE TABLE IF NOT EXISTS feed_deactivated_authors (
    author_id VARCHAR(120) PRIMARY KEY,
    masked BOOLEAN NOT NULL DEFAULT TRUE,
    erased BOOLEAN NOT NULL DEFAULT FALSE,
    last_event_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Sert les NOT EXISTS des requetes de candidats : la sous-requete ne lit que
-- ces deux colonnes.
CREATE INDEX IF NOT EXISTS idx_feed_deactivated_authors_masked
    ON feed_deactivated_authors(author_id, masked);
