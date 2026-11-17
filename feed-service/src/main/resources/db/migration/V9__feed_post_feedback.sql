-- Un avis du porteur sur une publication precise.
--
-- Distinct de feed_muted_authors, qui masque *tout un auteur* : ici le porteur
-- ecarte une seule publication (NOT_INTERESTED) ou en signale une qui lui
-- plait (INTERESTED, qui alimente feed_signals via adjustSignal).
--
-- Une seule ligne par couple (porteur, publication) : le dernier avis gagne,
-- ce qui permet de revenir sur un « Pas interesse » sans accumuler d'historique.
--
-- TIMESTAMP WITH TIME ZONE, et non l'alias TIMESTAMPTZ employe par les
-- migrations precedentes : c'est le meme type cote PostgreSQL, mais l'alias
-- n'est pas reconnu par H2, sur lequel ce script est joue par
-- FeedPostFeedbackMigrationTest.
CREATE TABLE feed_post_feedback (
    id UUID PRIMARY KEY,
    viewer_id VARCHAR(120) NOT NULL,
    post_id UUID NOT NULL,
    -- Nommee feedback_signal, et non signal : SIGNAL est un mot reserve de
    -- la norme SQL, que PostgreSQL tolere mais que d'autres moteurs
    -- refusent -- dont H2, sur lequel cette migration est testee.
    feedback_signal VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_feed_post_feedback UNIQUE(viewer_id, post_id)
);

-- Sert le NOT EXISTS de la requete du feed : l'index doit couvrir les trois
-- colonnes lues par la sous-requete, dans cet ordre.
CREATE INDEX idx_feed_post_feedback_exclusion
    ON feed_post_feedback(viewer_id, feedback_signal, post_id);

-- La legende d'une publication peut etre corrigee apres coup. La projection
-- porte la date de correction pour que la carte du Feed puisse afficher
-- « Modifie » sans un second appel a content-service.
ALTER TABLE feed_posts ADD COLUMN edited_at TIMESTAMP WITH TIME ZONE;
