-- Suppression de compte : desactivation immediate, effacement a l'echeance.
--
-- Trois ajouts, et une contrainte levee :
--   1. deux dates sur users, pour savoir quand la demande a ete faite et quand
--      l'effacement est du ;
--   2. account_deletion_codes, le code a six chiffres envoye par e-mail ;
--   3. account_reactivation_tokens, le jeton remis a la connexion d'un compte
--      en attente de suppression ;
--   4. password_hash devient nullable : l'effacement definitif doit pouvoir
--      retirer l'empreinte, et la colonne etait NOT NULL depuis V1.
--
-- Aucun nouveau statut a declarer en base : users.status est un VARCHAR(30)
-- sans contrainte de verification, et PENDING_DELETION est ajoute a l'enumeration
-- Java. DELETED existait deja.

ALTER TABLE users ALTER COLUMN password_hash DROP NOT NULL;

ALTER TABLE users ADD COLUMN IF NOT EXISTS deletion_requested_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS deletion_scheduled_at TIMESTAMP WITH TIME ZONE;

-- Sert la requete de l'ordonnanceur : les comptes dus, les plus anciens d'abord.
--
-- Index complet et non partiel : un `WHERE deletion_scheduled_at IS NOT NULL`
-- serait plus compact cote PostgreSQL, mais H2 ne connait pas les index
-- partiels et cette migration est jouee sur H2 par AccountDeletionMigrationTest.
-- La perte est negligeable : la colonne est nulle pour la quasi-totalite des
-- comptes, donc l'index reste tres petit.
CREATE INDEX IF NOT EXISTS idx_users_deletion_due
    ON users(deletion_scheduled_at);

-- Le code de suppression.
--
-- Une seule ligne vivante par compte : demander un nouveau code reecrit la
-- ligne, ce qui invalide le precedent sans laisser d'historique de codes.
-- Le code n'est jamais stocke en clair : code_hash porte un SHA-256, comme
-- OtpService le fait deja dans Redis.
--
-- sent_count et window_started_at portent la limite de trois envois par heure ;
-- attempts porte les cinq essais par code. Les deux compteurs sont dans la meme
-- ligne parce qu'ils encadrent le meme geste.
CREATE TABLE IF NOT EXISTS account_deletion_codes (
    user_id BIGINT PRIMARY KEY REFERENCES users(id),
    code_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    sent_count INTEGER NOT NULL DEFAULT 1,
    window_started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_sent_at TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Le jeton de reactivation.
--
-- Remis dans la reponse 403 d'une connexion valide pendant le delai de grace,
-- a usage unique et valable dix minutes. Plusieurs lignes par compte sont
-- possibles : chaque tentative de connexion en delivre un, et consommer le
-- dernier suffit.
CREATE TABLE IF NOT EXISTS account_reactivation_tokens (
    id UUID PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_reactivation_tokens_user
    ON account_reactivation_tokens(user_id, created_at DESC);
