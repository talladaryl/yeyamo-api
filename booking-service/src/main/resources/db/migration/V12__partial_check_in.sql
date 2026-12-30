-- F3.2 — L'ENTREE PARTIELLE d'une reservation d'offre.
--
-- La decision de Daryl : UN QR par reservation, mais l'equipe peut faire entrer
-- 1 a N personnes, en plusieurs fois. « 3 personnes · 0 entree » au premier scan,
-- puis « 1 restante » apres en avoir valide deux.
--
-- Le defaut ferme : `BookingEntity.checkIn` etait TOUT-OU-RIEN -- le statut
-- passait de CONFIRMED a CHECKED_IN pour la reservation entiere, et un second
-- scan rendait ALREADY_CHECKED_IN. Une famille de trois dont deux arrivent en
-- avance devait donc attendre, ou bien tout entrer d'un coup sans que personne
-- ne compte.
--
-- IDEMPOTENTE : ADD COLUMN IF NOT EXISTS, CREATE TABLE IF NOT EXISTS, aucun
-- DELETE, aucun TRUNCATE, aucun index partiel.

-- 1. Le compteur d'entrees.
--
-- NOT NULL DEFAULT 0 : PostgreSQL 11+ remplit les lignes existantes sans
-- reecrire la table. C'est le SEUL cas ou un ADD COLUMN remplit quelque chose,
-- et il est volontaire ici -- zero entree est la verite pour une reservation
-- qui n'a pas encore ete scannee.
ALTER TABLE bookings
    ADD COLUMN IF NOT EXISTS checked_in_count INTEGER NOT NULL DEFAULT 0;

-- 2. Les reservations DEJA entrees valent leur effectif complet.
--
-- Ce n'est pas un ecrasement : la colonne vient d'etre creee et vaut 0 partout.
-- Sans cette initialisation, une reservation deja scannee s'afficherait
-- « 0 entree » et autoriserait N entrees de plus -- exactement ce que F3.2
-- interdit. Le filtre sur `checked_in_count = 0` rend l'instruction rejouable
-- sans jamais defaire un comptage posterieur.
UPDATE bookings
SET checked_in_count = quantity
WHERE status = 'CHECKED_IN'
  AND checked_in_count = 0;

-- 3. Le compteur ne peut jamais depasser l'effectif.
--
-- La regle est portee par la BASE et pas seulement par le code : c'est elle qui
-- tranche si deux scans concurrents passent le controle applicatif en meme
-- temps. Le bloc est conditionnel, `ADD CONSTRAINT` n'ayant pas de
-- `IF NOT EXISTS` en PostgreSQL.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_bookings_checked_in_count'
    ) THEN
        ALTER TABLE bookings
            ADD CONSTRAINT ck_bookings_checked_in_count
            CHECK (checked_in_count >= 0 AND checked_in_count <= quantity);
    END IF;
END $$;

-- 4. Le journal des entrees : qui a scanne, combien, quand.
--
-- `idempotency_key` + l'index unique font l'idempotence face a un double scan :
-- rejouer la meme validation ne compte pas deux fois. La cle est fournie par
-- l'ecran de l'equipe, comme pour la creation d'une reservation
-- (`booking_command_receipts`).
--
-- L'index n'est PAS partiel : la cle est obligatoire, donc il n'y a pas de NULL
-- a tolerer.
CREATE TABLE IF NOT EXISTS booking_check_ins (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES bookings(id) ON DELETE CASCADE,
    people INTEGER NOT NULL CHECK (people > 0),
    scanned_by VARCHAR(120) NOT NULL,
    idempotency_key VARCHAR(160) NOT NULL,
    scanned_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_booking_check_in_idempotency UNIQUE (booking_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_booking_check_ins_booking
    ON booking_check_ins (booking_id, scanned_at);
