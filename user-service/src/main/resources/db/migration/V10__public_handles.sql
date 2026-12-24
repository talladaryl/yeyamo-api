-- T2-D 1.2 — L'identifiant public d'un compte, enfin cote serveur.
--
-- Ce qui n'existait pas : aucune colonne d'identifiant public, ni ici ni dans
-- auth-service. Le « @… » affiche etait calcule SUR LE TELEPHONE
-- (auth.service.ts:22-25), avec le repli litteral « Explorateur » -- d'ou
-- « @explorateur ». Un identifiant calcule localement ne peut etre ni unique, ni
-- stable, ni servir de lien : deux comptes de meme nom obtenaient le meme, et un
-- changement de nom le changeait en silence.
--
-- `public_handle` est nullable : la colonne est ajoutee sur une table peuplee, et
-- c'est le rattrapage au demarrage qui la remplit -- il doit lire le nom
-- commercial des partenaires dans partner-service, ce qu'une migration SQL ne
-- peut pas faire. Tant qu'un compte n'en a pas, l'API rend `null` et
-- l'application retombe sur son calcul d'avant : aucune regression.
--
-- `handle_source` dit si l'identifiant a ete GENERE ou CHOISI explicitement.
-- C'est ce qui garantit qu'un identifiant choisi n'est JAMAIS reecrit par
-- l'approbation d'un partenaire : seul un `GENERATED` est remplace.
--
-- L'unicite est posee sans tenir compte de la casse, parce que @CafeDuPort et
-- @cafeduport doivent etre le meme compte. Les valeurs ecrites sont de toute
-- facon deja en minuscules.
--
-- Idempotente : ADD COLUMN IF NOT EXISTS, CREATE TABLE IF NOT EXISTS,
-- CREATE UNIQUE INDEX IF NOT EXISTS. Aucun DELETE, aucun TRUNCATE, aucune valeur
-- existante ecrasee. Type TIMESTAMP WITH TIME ZONE, aucun index partiel.

ALTER TABLE user_profiles ADD COLUMN IF NOT EXISTS public_handle VARCHAR(30);
ALTER TABLE user_profiles ADD COLUMN IF NOT EXISTS handle_source VARCHAR(20);

CREATE UNIQUE INDEX IF NOT EXISTS uk_user_profiles_public_handle
    ON user_profiles(LOWER(public_handle));

-- Les anciens identifiants, conserves pour que les liens et les mentions
-- continuent de mener au profil -- et pour qu'aucun autre compte ne puisse les
-- reprendre. Un alias n'expire pas : un lien partage il y a six mois doit
-- toujours aboutir, et reattribuer un ancien identifiant permettrait de recevoir
-- le trafic de quelqu'un d'autre.
CREATE TABLE IF NOT EXISTS user_profile_handle_aliases (
    handle VARCHAR(30) PRIMARY KEY,
    auth_user_id VARCHAR(120) NOT NULL,
    replaced_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_handle_aliases_user
    ON user_profile_handle_aliases(auth_user_id);

-- La trace du rattrapage, pour qu'il ne se rejoue jamais.
CREATE TABLE IF NOT EXISTS user_handle_backfills (
    id VARCHAR(80) PRIMARY KEY,
    handles_assigned INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
