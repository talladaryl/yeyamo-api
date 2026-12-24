-- T2-B 1.6 : marqueur du rattrapage de publication des etablissements partenaires.
--
-- Jusqu'a T2-B, l'application envoyait `status: 'DRAFT'` en dur a la creation
-- d'un etablissement par un partenaire approuve. Le lieu restait donc brouillon :
-- invisible des listes publiques, qui filtrent toutes sur PUBLISHED ; jamais
-- recopie en document de decouverte, parce que l'indexeur n'active que ce qui est
-- publie ; et absent de la file de validation de la console.
--
-- PartnerPlacePublicationBackfill publie une fois ces lieux-la, et republie
-- `place.updated` pour qu'ils traversent la chaine d'indexation. Cette table
-- garantit qu'une seule fois, meme apres redemarrage.
--
-- Aucune donnee n'est modifiee ici : la migration ne cree qu'un marqueur. Le
-- rattrapage lui-meme est du code, il lit le statut du partenaire avant de
-- publier quoi que ce soit, et il ne touche jamais un brouillon sans partenaire.
CREATE TABLE IF NOT EXISTS place_publication_backfills (
    id VARCHAR(60) PRIMARY KEY,
    places_published INTEGER NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
