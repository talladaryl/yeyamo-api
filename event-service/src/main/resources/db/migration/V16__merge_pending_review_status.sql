-- T2-C 1.3 — Fusion de PENDING et PENDING_REVIEW en un seul statut.
--
-- Le defaut : l'enumeration portait deux valeurs pour la MEME idee -- une
-- activite en attente de moderation. `PENDING` etait pose par l'initialiseur de
-- champ de l'entite et par la creation d'une activite non publique
-- (EventService:283) ; `PENDING_REVIEW` etait pose par la transition explicite
-- DRAFT -> PENDING_REVIEW. Chaque lecture devait alors ecrire
-- `case PENDING, PENDING_REVIEW`, et tout oubli d'une des deux valeurs est un
-- defaut silencieux.
--
-- Le statut canonique retenu est PENDING_REVIEW : c'est le nom qui dit ce qui
-- est attendu, et la cible de la seule transition explicite du modele.
-- `PENDING` reste dans l'enumeration Java comme ALIAS DE LECTURE, pour que les
-- anciens messages Kafka et tout enregistrement residuel restent lisibles ; plus
-- aucun chemin d'ecriture ne le produit.
--
-- Au 24/12/2026, la production ne porte AUCUNE ligne dans l'un ou l'autre de ces
-- statuts (DRAFT 3, PUBLISHED 3) : cette migration est donc sans effet
-- aujourd'hui. Elle reste necessaire pour tout environnement qui en aurait, et
-- elle est idempotente -- rejouable sans difference, sans DELETE, sans TRUNCATE,
-- et sans jamais remplacer une valeur par NULL.

UPDATE events
SET status = 'PENDING_REVIEW',
    updated_at = COALESCE(updated_at, created_at)
WHERE status = 'PENDING';
