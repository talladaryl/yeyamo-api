-- 3b.1 b et 3b.2 b - L'identifiant d'origine et l'image de couverture.
--
-- external_id : l'identifiant de l'element CHEZ SON PROPRIETAIRE. `source_id`
-- vaut « catalog:<assetId> », c'est-a-dire l'identifiant du CATALOGUE : le mobile
-- ouvrait donc GET /api/v1/places/<assetId> et recevait 404, puisque place-service
-- connait un autre identifiant (« Hotel Mont Febe » : 0e6838f8 au catalogue,
-- 30603b89 chez place-service). La charge utile de catalog.asset.synchronized
-- porte deja `externalId` ; il n'etait pas conserve.
--
-- cover_media_id : l'identifiant du media de couverture, JAMAIS une URL. Une URL
-- signee a une duree de vie ; la stocker la rendrait fausse au bout de quelques
-- heures. L'URL est produite a la lecture, selon la regle de media-service.
--
-- NULL pour toutes les lignes existantes, et c'est voulu : aucune valeur n'est
-- ecrasee. Les documents deja projetes reprendront ces champs a leur prochaine
-- synchronisation, que la republication des lieux declenche.
--
-- Idempotente : ADD COLUMN IF NOT EXISTS, aucun DELETE, aucun TRUNCATE, aucun
-- index partiel. Aucune date, donc la question de TIMESTAMP WITH TIME ZONE ne se
-- pose pas ici.
ALTER TABLE discovery_documents ADD COLUMN IF NOT EXISTS external_id VARCHAR(120);
ALTER TABLE discovery_documents ADD COLUMN IF NOT EXISTS cover_media_id VARCHAR(80);

-- L'index sert la recherche par identifiant d'origine, que le rattrapage et la
-- navigation utilisent. Complet, jamais partiel.
CREATE INDEX IF NOT EXISTS idx_discovery_documents_external_id
    ON discovery_documents (external_id);
