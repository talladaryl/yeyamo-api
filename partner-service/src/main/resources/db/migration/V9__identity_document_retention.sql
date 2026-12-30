-- F6.2. La PIECE D'IDENTITE s'efface 90 jours apres la decision.
--
-- CE QUE CELA FERME. Le fichier d'une piece d'identite -- carte nationale ou
-- passeport du responsable -- restait sur le disque pour toujours, bien apres que
-- le dossier ait ete approuve ou refuse. C'est la donnee la plus sensible que le
-- service detienne, et plus rien n'en justifiait la conservation une fois la
-- decision prise.
--
-- CE QUI EST CONSERVE, et c'est voulu : le TYPE de piece
-- (`identity_document_kind`), la FACE (`document_side`), la DATE de depot
-- (`uploaded_at`) et le RESULTAT du dossier (`partners.status`,
-- `partners.status_reason`, `partners.status_changed_at`). Une verification
-- d'identite doit pouvoir etre prouvee des annees plus tard ; c'est le FICHIER
-- qui n'a plus de raison d'exister, pas la trace de son examen.
--
-- `purged_at` dit QUAND le fichier a ete efface. Nulle tant qu'il existe.
--
-- POURQUOI `storage_key` N'EST PAS VIDEE ICI. La colonne est NOT NULL UNIQUE
-- depuis V1 ; la mettre a NULL demanderait de relacher la contrainte, donc
-- d'accepter plusieurs lignes sans cle. La tache de purge y ecrit un temoin
-- (`purged:<id>`), qui n'est resolvable par aucun stockage : l'adaptateur de
-- fichiers cherche un chemin relatif, et aucun fichier ne porte ce nom.
--
-- Idempotente : ADD COLUMN IF NOT EXISTS et CREATE INDEX IF NOT EXISTS. Aucun
-- DELETE, aucun TRUNCATE, aucun index partiel, aucune valeur existante ecrasee.
-- La date est en TIMESTAMP WITH TIME ZONE.

ALTER TABLE partner_documents
    ADD COLUMN IF NOT EXISTS purged_at TIMESTAMP WITH TIME ZONE;

-- Le balayage lit `purged_at IS NULL` ; un index simple suffit, et la regle
-- interdit les index partiels.
CREATE INDEX IF NOT EXISTS idx_partner_documents_purged_at
    ON partner_documents (purged_at);
