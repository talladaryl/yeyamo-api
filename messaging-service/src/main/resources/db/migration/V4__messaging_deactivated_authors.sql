-- Les comptes en attente de suppression, ou effaces.
--
-- Projection locale, alimentee par les trois evenements de cycle de vie du
-- compte. Meme raison que dans content-service, feed-service et
-- interaction-service : le masquage doit se faire *par personne*, parce qu'un
-- jeton d'acces reste valide jusqu'a trente minutes apres la desactivation et
-- que la personne peut encore envoyer un message dans cet intervalle.
--
-- Comme dans interaction-service, `masked` repasse a FALSE a l'effacement : les
-- messages sont *conserves et anonymises*, donc ils doivent redevenir visibles,
-- signes « Compte supprime ». Pendant le delai de grace, en revanche, ils sont
-- caches comme le reste. `erased` rend l'etat absorbant.
CREATE TABLE IF NOT EXISTS messaging_deactivated_authors (
    author_id VARCHAR(120) PRIMARY KEY,
    masked BOOLEAN NOT NULL DEFAULT TRUE,
    erased BOOLEAN NOT NULL DEFAULT FALSE,
    last_event_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_messaging_deactivated_authors_masked
    ON messaging_deactivated_authors(author_id, masked);
