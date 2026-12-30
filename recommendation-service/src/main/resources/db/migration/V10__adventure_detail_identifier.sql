-- F5.1. L'IDENTIFIANT qui ouvre la fiche d'une proposition.
--
-- Le constat : une proposition de planning n'etait pas touchable, et elle ne
-- pouvait pas l'etre -- rien dans la reponse ne disait quelle fiche ouvrir. Le
-- `target_id` d'un LIEU est l'identifiant de l'actif de catalogue, pas celui que
-- la fiche d'un lieu attend : l'application route sur `/(places)/{id}` avec
-- l'identifiant EXTERNE, celui que catalog-service transporte deja dans
-- `externalId` de ses evenements et que la projection ignorait.
--
-- Les deux colonnes sont AJOUTEES, nullables, sans valeur par defaut : une
-- proposition deja enregistree reste telle quelle, et l'application retombe
-- alors sur son `target_id` -- ce qui reste juste pour un evenement, dont les
-- deux identifiants coincident.
--
-- `IF NOT EXISTS` des deux cotes : la migration est rejouable.

ALTER TABLE recommendation_candidates
    ADD COLUMN IF NOT EXISTS external_id VARCHAR(120);

ALTER TABLE adventure_plan_items
    ADD COLUMN IF NOT EXISTS external_id VARCHAR(120);

-- Un index n'est pas pose : cette colonne n'est jamais un critere de recherche,
-- elle n'est lue qu'avec la ligne qui la porte.
