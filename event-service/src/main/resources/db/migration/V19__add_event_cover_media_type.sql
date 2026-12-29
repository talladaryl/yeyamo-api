-- F2.2 — La NATURE de la couverture d'un evenement : image ou video.
--
-- Le defaut : `events.cover_media_id` dit QUEL media est la couverture, jamais de
-- quelle nature il est. Une carte d'Explorer ne peut donc pas savoir s'il faut y
-- poser le badge de lecture, et la page d'un evenement devait interroger
-- media-service pour chaque couverture, une requete par carte affichee.
--
-- La valeur est renseignee a l'ecriture, par event-service, qui connait deja le
-- type : `MediaOwnershipClient.Summary.mediaType()` le lui rend au moment ou il
-- verifie la propriete du media. Aucune requete nouvelle n'est introduite.
--
-- IDEMPOTENTE : ADD COLUMN IF NOT EXISTS, aucun DELETE, aucun TRUNCATE, aucun
-- index partiel, et aucune valeur existante n'est ecrasee.
--
-- PAS DE DEFAUT, et c'est delibere. Un `DEFAULT 'IMAGE'` remplirait toutes les
-- lignes existantes d'une affirmation que personne n'a verifiee -- y compris pour
-- les couvertures qui sont des videos. NULL signifie « on ne sait pas encore », et
-- c'est le rattrapage qui tranche, en demandant a media-service. Une carte dont le
-- type est NULL se comporte exactement comme avant : pas de badge.
ALTER TABLE events
    ADD COLUMN IF NOT EXISTS cover_media_type VARCHAR(16);

-- La contrainte n'accepte que les deux valeurs que le domaine connait, et tolere
-- NULL. `NOT VALID` n'est pas utilise : la colonne vient d'etre creee, donc
-- aucune ligne existante ne peut la violer, et la validation est immediate.
--
-- Le bloc est conditionnel parce que `ADD CONSTRAINT` n'a pas de `IF NOT EXISTS`
-- en PostgreSQL : rejouer la migration echouerait sans lui.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_events_cover_media_type'
    ) THEN
        ALTER TABLE events
            ADD CONSTRAINT ck_events_cover_media_type
            CHECK (cover_media_type IS NULL OR cover_media_type IN ('IMAGE', 'VIDEO'));
    END IF;
END $$;

-- La trace du rattrapage, sur le modele de `event_publication_backfills` (V18).
--
-- Pourquoi une table et non une colonne : le rattrapage doit REESSAYER seul tant
-- que media-service ne repond pas, et s'arreter definitivement une fois abouti.
-- Une ligne ici est la marque d'aboutissement ; son absence veut dire « a
-- refaire au prochain demarrage ».
CREATE TABLE IF NOT EXISTS event_cover_type_backfills (
    id VARCHAR(80) PRIMARY KEY,
    events_resolved INTEGER NOT NULL,
    events_pending INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
