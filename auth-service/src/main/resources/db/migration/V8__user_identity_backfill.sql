-- T2-A 1.4 : marqueur du rattrapage d'identite.
--
-- Le profil social est cree par `user.created`, emis une seule fois a
-- l'inscription. Un compte dont cet evenement a echoue n'avait plus aucun moyen
-- d'obtenir son profil, et apparaissait « Profil indisponible » aux autres
-- comptes. UserIdentityBackfill republie l'identite de chaque compte une fois,
-- sous le type dedie `user.identity_backfill` ; cette table garantit qu'une
-- seule fois.
--
-- Aucune migration appliquee n'est modifiee, rien n'est supprime, et elle est
-- rejouable : le meme nom de table ne sera jamais recree.
CREATE TABLE IF NOT EXISTS user_identity_backfills (
    id VARCHAR(60) PRIMARY KEY,
    accounts_published INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
