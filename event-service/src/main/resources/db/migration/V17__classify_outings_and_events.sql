-- T2-C 2.3 — Classer chaque activite existante : sortie ou evenement.
--
-- Le defaut : `events` n'a jamais porte de colonne de type. Une sortie sociale et
-- un evenement billetterie vivaient dans la meme table, distingues seulement par
-- `organizer_type`, et chaque lecture devait rededuire la regle pour son compte.
-- C'est ce qui a produit C4 : un evenement de partenaire publie en public a recu
-- un groupe de sortie, parce que le consommateur ne regardait que la visibilite.
--
-- La regle de classement, explicite et unique :
--   organizer_type = 'PARTNER'  -> EVENT   (billetterie, equipe de controle)
--   organizer_type = 'EXPLORER' -> OUTING  (activite sociale, groupe de discussion)
--
-- `organizer_type` est pose a la creation (EventService:273) et n'est jamais
-- modifie ensuite : c'est donc une base sure. La presence de types de billets
-- vit dans ticket-service et ne peut pas etre lue ici ; elle sert a reperer les
-- cas AMBIGUS, pas a classer -- un evenement de partenaire sans billets reste un
-- evenement, et une sortie d'explorateur ne peut pas en avoir.
--
-- Au 24/12/2026 la production porte 6 activites : 3 PARTNER (1 PUBLISHED,
-- 3 DRAFT) et 2 EXPLORER PUBLISHED. Aucune n'a d'organizer_type nul.
--
-- Idempotente : la colonne est ajoutee si absente, et le remplissage ne touche
-- QUE les lignes dont la valeur est nulle. Aucun DELETE, aucun TRUNCATE, aucune
-- valeur existante ecrasee.

ALTER TABLE events ADD COLUMN IF NOT EXISTS activity_kind VARCHAR(20);

UPDATE events
SET activity_kind = 'EVENT'
WHERE activity_kind IS NULL
  AND organizer_type = 'PARTNER';

UPDATE events
SET activity_kind = 'OUTING'
WHERE activity_kind IS NULL
  AND organizer_type = 'EXPLORER';

-- Filet : une activite sans organizer_type -- aucune aujourd'hui -- est une
-- sortie, le modele le plus restrictif des deux : pas de billetterie, pas
-- d'equipe de controle, pas de droit de scan.
UPDATE events
SET activity_kind = 'OUTING'
WHERE activity_kind IS NULL;

CREATE INDEX IF NOT EXISTS idx_events_activity_kind ON events(activity_kind, status, start_at);
