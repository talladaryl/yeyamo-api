-- T2-C 7.3 — La trace du rattrapage des publications d'evenements.
--
-- Le defaut : la diffusion sociale n'etait demandee qu'a la CREATION, et
-- seulement pour une sortie publique publiee d'emblee. Un evenement de partenaire
-- nait DRAFT et se publie plus tard par sa propre route : ce chemin ne demandait
-- rien, donc aucune publication n'etait creee. En production, deux sorties ont
-- leur `feed_post_id` et l'evenement de partenaire est en `NOT_REQUESTED`, sans
-- publication.
--
-- Les evenements deja PUBLISHED ne peuvent pas etre rattrapes en SQL : creer la
-- publication est l'affaire de content-service, qui la cree en recevant
-- `event.published`. Le rattrapage republie donc cet evenement au demarrage, une
-- seule fois, et cette table en garde la trace.
--
-- Idempotente : CREATE TABLE IF NOT EXISTS, aucune donnee touchee.

CREATE TABLE IF NOT EXISTS event_publication_backfills (
    id VARCHAR(80) PRIMARY KEY,
    events_republished INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
