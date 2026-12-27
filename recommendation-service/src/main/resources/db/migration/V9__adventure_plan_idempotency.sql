-- AP 2.1 c. Une cle de tentative sur l'enregistrement d'un planning.
--
-- Ce qu'on a constate : `AdventurePlanService.create` genere un UUID neuf a
-- chaque appel. Un double appui, ou un renvoi apres un reseau coupe, cree donc
-- DEUX plannings identiques -- et l'ecran d'apercu ne desactive pas son bouton
-- pendant l'envoi. La liste « Mes plannings » se remplit de doublons que rien ne
-- distingue.
--
-- La cle est NULLE pour les lignes existantes, et le restera : PostgreSQL
-- considere deux NULL comme distincts dans un index unique, donc aucune des
-- lignes deja enregistrees n'entre en conflit, et aucune n'est modifiee.
--
-- Idempotente (IF NOT EXISTS), sans DELETE, sans TRUNCATE, sans index partiel,
-- et sans ecraser aucune valeur existante.
ALTER TABLE adventure_plans
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(120);

-- Index unique SANS clause WHERE : ce n'est donc pas un index partiel. Les NULL
-- y sont distincts, ce qui laisse coexister toutes les lignes sans cle.
CREATE UNIQUE INDEX IF NOT EXISTS uk_adventure_plan_idempotency
    ON adventure_plans(user_id, idempotency_key);
