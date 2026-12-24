-- Les blocages connus localement par feed-service (H1.2).
--
-- POURQUOI CETTE TABLE EXISTE
-- Le fil demandait la liste des comptes masques a user-service a chaque page.
-- Quand cette route a commence a refuser, le fil entier est devenu indisponible
-- pendant plus de trente heures : une seule dependance en lecture suffisait a
-- tout arreter. Cette projection est le dernier echelon de repli -- apres
-- l'appel en direct, puis le cache -- pour que le fil continue de s'afficher
-- SANS jamais montrer les publications d'un compte bloque.
--
-- LES DEUX SENS
-- Un blocage ferme dans les deux sens : le bloqueur ne voit plus le bloque, et
-- le bloque ne voit plus le bloqueur. Une seule ligne par paire suffit donc, et
-- la lecture interroge les deux colonnes.
--
-- LES IDENTIFIANTS
-- Des identifiants d'AUTHENTIFICATION, comme feed_posts.author_id : les
-- identifiants de profil que portait seul social.blocked ne disent rien a ce
-- service. user-service ajoute desormais les deux (H1.2).
--
-- Idempotente, sans DELETE ni TRUNCATE. Pas d'index partiel : H2 n'en a pas.
CREATE TABLE IF NOT EXISTS feed_blocked_authors (
    id UUID PRIMARY KEY,
    blocker_id VARCHAR(120) NOT NULL,
    blocked_id VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_feed_blocked_author UNIQUE(blocker_id, blocked_id)
);

-- Une lecture par spectateur interroge les deux sens : un index par colonne.
CREATE INDEX IF NOT EXISTS idx_feed_blocked_authors_blocker
    ON feed_blocked_authors(blocker_id);
CREATE INDEX IF NOT EXISTS idx_feed_blocked_authors_blocked
    ON feed_blocked_authors(blocked_id);
