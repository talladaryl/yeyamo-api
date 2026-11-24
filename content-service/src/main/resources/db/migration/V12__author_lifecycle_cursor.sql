-- Le curseur d'ordre des evenements de cycle de vie, par auteur.
--
-- V11 ne gardait la ligne que pendant le masquage : la reactivation la
-- supprimait, et avec elle toute memoire de ce qui avait deja ete applique. La
-- ligne devient donc permanente des le premier evenement, et c'est `masked` qui
-- dit si le contenu est actuellement cache.
--
-- Migration separee plutot que modification de V11 : V11 peut deja avoir ete
-- appliquee sur un environnement, et Flyway refuserait un changement de somme
-- de controle.
--
-- `erased` rend user.deleted absorbant : aucun evenement ulterieur ne redonne
-- de la visibilite a un auteur efface.
ALTER TABLE content_deactivated_authors ADD COLUMN IF NOT EXISTS masked BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE content_deactivated_authors ADD COLUMN IF NOT EXISTS erased BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE content_deactivated_authors ADD COLUMN IF NOT EXISTS last_event_at TIMESTAMP WITH TIME ZONE;
