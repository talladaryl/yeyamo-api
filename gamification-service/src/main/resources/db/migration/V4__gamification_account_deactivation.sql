-- Le classement est public : une personne en attente de suppression doit en
-- disparaitre.
--
-- Deux colonnes sur la ligne de profil, plutot qu'une table de projection :
-- gamification_profiles porte deja exactement une ligne par personne, c'est
-- donc le bon endroit. `deactivated` masque la personne du classement et du
-- rang ; `lifecycle_event_at` ecarte un evenement de cycle arrive en retard.
--
-- A l'effacement, la ligne est supprimee : le caractere absorbant est alors
-- acquis sans drapeau, puisqu'il n'y a plus rien a masquer ni a demasquer.
ALTER TABLE gamification_profiles ADD COLUMN IF NOT EXISTS deactivated BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE gamification_profiles ADD COLUMN IF NOT EXISTS lifecycle_event_at TIMESTAMP WITH TIME ZONE;

-- Sert le classement, qui trie par XP decroissant parmi les seuls profils actifs.
CREATE INDEX IF NOT EXISTS idx_gamification_profiles_leaderboard
    ON gamification_profiles(deactivated, total_xp DESC, user_id ASC);
