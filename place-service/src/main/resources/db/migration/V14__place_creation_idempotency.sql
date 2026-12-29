-- F0.2 - La creation d'un lieu devient idempotente.
--
-- CE QUE LA PRODUCTION A MONTRE (28/12, recette de Daryl, lieu « Falaise A ») :
--   12:03:31  POST /api/v1/places part du mobile
--   12:03:47  le mobile abandonne, delai client de 16 s, sans statut
--   12:03:49  la passerelle repond 503 apres 18 140 ms
--   12:03:50  place-service CREE POURTANT le lieu, PUBLISHED
--   12:03:56  second essai : 500 INTERNAL_ERROR, concurrent de la fin du premier
--   12:04:04+ trois essais : 409 PLACE_SLUG_EXISTS
-- Le lieu existait depuis 12:03:50 et la personne a vu « Creation impossible »
-- quatre fois de suite. Aucun doublon ce jour-la, mais par chance seulement :
-- deux essais concurrents dont aucun n'avait encore ecrit en auraient produit un.
--
-- LA COLONNE. La cle de tentative est portee par la ligne, et l'index unique est
-- sur (partner_id, idempotency_key) : deux partenaires peuvent envoyer la meme
-- chaine sans se gener, et c'est le client qui la choisit.
--
-- POURQUOI PAS D'INDEX PARTIEL. La regle du depot l'interdit, et il n'est pas
-- necessaire : PostgreSQL traite deux NULL comme DISTINCTS dans un index unique,
-- donc les milliers de lieux sans cle -- ceux d'avant, et tous ceux crees par la
-- route d'administration -- ne se genent pas entre eux.
--
-- ADD COLUMN NE REMPLIT RIEN, et c'est voulu ici : une cle de tentative n'a de
-- sens que pour la tentative qui l'a portee. Les lignes existantes gardent NULL,
-- ce qui les exclut de toute reponse idempotente. Aucun rattrapage a faire.
--
-- Idempotente, en TIMESTAMPTZ (sans nouvelle colonne de date), sans DELETE, sans
-- TRUNCATE, sans index partiel, et elle n'ecrase aucune valeur existante.

ALTER TABLE places
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(120);

CREATE UNIQUE INDEX IF NOT EXISTS uk_place_partner_idempotency
    ON places(partner_id, idempotency_key);
