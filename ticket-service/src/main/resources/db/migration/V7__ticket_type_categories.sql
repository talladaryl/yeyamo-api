-- T2-C 4.3 — Une categorie par type de billet.
--
-- Le defaut : `ticket_types` n'avait aucune colonne de categorie. `code` et
-- `name` etaient du texte libre -- la production contient un seul type, de code
-- `CONCERT_TIAKOLA` -- donc rien n'empechait un evenement d'avoir deux fois la
-- meme categorie, et l'application n'avait aucune etiquette coherente a
-- afficher sur la selection, le billet, « Mes billets » et l'ecran de controle.
--
-- La regle de reprise, identique a `TicketCategory.resolve` :
--   un code qui nomme une categorie connue la recoit ;
--   tout autre code recoit STANDARD, le niveau d'entree.
--
-- Au 24/12/2026 la production compte un seul type de billet, `CONCERT_TIAKOLA`,
-- prix 0.00, 500 places, ACTIVE : il recoit donc STANDARD.
--
-- Idempotente : la colonne est ajoutee si absente, le remplissage ne touche QUE
-- les lignes nulles. Aucun DELETE, aucun TRUNCATE, aucune valeur existante
-- ecrasee. La contrainte d'unicite est posee APRES le remplissage, et seulement
-- si elle n'existe pas deja.

ALTER TABLE ticket_types ADD COLUMN IF NOT EXISTS category VARCHAR(20);

UPDATE ticket_types
SET category = upper(trim(code))
WHERE category IS NULL
  AND upper(trim(code)) IN ('STANDARD', 'CLASSIQUE', 'PREMIUM', 'VIP', 'VVIP');

UPDATE ticket_types
SET category = 'STANDARD'
WHERE category IS NULL;

-- Une categorie au plus une fois par evenement : la contrainte porte sur la
-- configuration de vente, qui est en relation un-a-un avec l'evenement
-- (`ticket_sale_configurations.event_id` est unique par evenement).
--
-- Posee en index UNIQUE plutot qu'en contrainte de table pour rester
-- idempotente avec IF NOT EXISTS. Elle ne peut echouer que si un evenement
-- porte deja deux types de la meme categorie : il n'y en a aucun aujourd'hui,
-- la production n'ayant qu'un seul type au total.
CREATE UNIQUE INDEX IF NOT EXISTS uk_ticket_types_configuration_category
    ON ticket_types(sale_configuration_id, category);
