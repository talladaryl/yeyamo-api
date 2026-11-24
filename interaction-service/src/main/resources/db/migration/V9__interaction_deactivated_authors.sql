-- Les auteurs dont le compte est en attente de suppression, ou efface.
--
-- Projection locale, alimentee par les trois evenements de cycle de vie du
-- compte. Meme raison que dans content-service et feed-service : le masquage
-- doit se faire *par auteur*, parce qu'un jeton d'acces reste valide jusqu'a
-- trente minutes apres la desactivation et que la personne peut encore
-- commenter ou laisser un avis dans cet intervalle.
--
-- Particularite de ce service : a l'effacement, `masked` repasse a FALSE. Les
-- commentaires et les avis sont *conserves et anonymises* -- ils doivent donc
-- redevenir visibles, signes « Compte supprime », une fois le compte efface.
-- Pendant le delai de grace, en revanche, ils sont caches comme le reste.
-- `erased` reste TRUE et rend l'etat absorbant.
CREATE TABLE IF NOT EXISTS interaction_deactivated_authors (
    author_id VARCHAR(120) PRIMARY KEY,
    masked BOOLEAN NOT NULL DEFAULT TRUE,
    erased BOOLEAN NOT NULL DEFAULT FALSE,
    last_event_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_interaction_deactivated_authors_masked
    ON interaction_deactivated_authors(author_id, masked);
