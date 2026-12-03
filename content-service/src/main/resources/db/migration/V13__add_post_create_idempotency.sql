-- R1 : rejouer POST /api/v1/posts avec la meme cle ne cree pas une seconde
-- publication.
--
-- Meme forme que story_create_idempotency (V8), y compris TIMESTAMPTZ : les deux
-- tables doivent se lire de la meme facon, et un ecart de type entre deux tables
-- qui font le meme travail couterait plus cher qu'il ne rapporte.
--
-- La cle est portee par (author_id, idempotency_key) et non par la seule cle :
-- deux personnes peuvent emettre le meme UUID, et un identifiant devine par un
-- tiers ne doit jamais lui rendre la publication de quelqu'un d'autre.
CREATE TABLE post_create_idempotency (
    id UUID PRIMARY KEY,
    author_id VARCHAR(100) NOT NULL,
    idempotency_key VARCHAR(160) NOT NULL,
    post_id UUID NOT NULL REFERENCES content_posts(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_post_create_idempotency_author_key UNIQUE (author_id, idempotency_key)
);

-- Pour une purge ulterieure des enregistrements anciens. La cle doit tenir au
-- moins 24 h ; rien ne les supprime aujourd'hui, donc elle tient indefiniment.
-- Cet index est ce qui rendra la purge possible sans parcours complet.
CREATE INDEX idx_post_create_idempotency_created_at ON post_create_idempotency (created_at);
