/**
 * CP 5 — ajouter un lieu : le référentiel, et une seule saisie de localisation.
 *
 * <p>Constats de Daryl : à l'étape 2, les listes « Région » (obligatoire) et
 * « Ville » étaient vides — création bloquée — et l'étape 1 demandait déjà une
 * « Localisation générale » avant que l'étape 2 redemande l'adresse exacte.</p>
 *
 * <p>Causes lues dans le code :</p>
 * <ol>
 *   <li>Les tables `regions` et `cities` de place-service n'avaient JAMAIS été
 *       amorcées : `V9` amorce les catégories, rien n'amorçait la géographie.
 *       `GET /api/v1/regions` répondait 200 avec une liste vide — contrat
 *       respecté, aucune donnée. (Migration `V12`, couverte côté serveur par
 *       `CameroonGeographySeedTest`.)</li>
 *   <li>La « Localisation générale » de l'étape 1 n'était même pas envoyée au
 *       serveur : `createPlace` n'envoie que l'adresse exacte, la région, la
 *       ville et les coordonnées.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_place_location.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const {
  matchRegionAndCity,
  addressNamesCity,
  normalizePlaceName,
  NEAREST_CITY_LIMIT_METRES,
} = require(PROJECT_ROOT + '/src/features/places/place-location.ts');

const { scenario, runAll } = createRunner();

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
}

/** Un extrait du référentiel servi par `GET /cities`, forme réelle. */
const REFERENCE = [
  { id: 'c-douala', name: 'Douala', regionId: 5, latitude: 4.0511, longitude: 9.7679 },
  { id: 'c-edea', name: 'Edéa', regionId: 5, latitude: 3.8, longitude: 10.1333 },
  { id: 'c-yaounde', name: 'Yaoundé', regionId: 2, latitude: 3.8667, longitude: 11.5167 },
  { id: 'c-kribi', name: 'Kribi', regionId: 9, latitude: 2.9369, longitude: 9.91 },
  { id: 'c-buea', name: 'Buéa', regionId: 10, latitude: 4.1527, longitude: 9.292 },
  { id: 'c-limbe', name: 'Limbe', regionId: 10, latitude: 4.0228, longitude: 9.195 },
  { id: 'c-sans-position', name: 'Tibati', regionId: 1, latitude: null, longitude: null },
];

// ---------------------------------------------------------------------------
// Le préremplissage
// ---------------------------------------------------------------------------

scenario('Une adresse qui NOMME sa ville prérenseigne les deux listes', (check) => {
  const match = matchRegionAndCity(
    { formattedAddress: 'Rue Joss, Akwa, Douala, Cameroun', latitude: 4.05, longitude: 9.7 },
    REFERENCE,
  );
  check('la ville est trouvée', match && match.cityId === 'c-douala', JSON.stringify(match));
  check('et sa région avec elle', match && match.regionId === 5);
  check('par le nom, pas par la distance', match && match.by === 'name', match && match.by);
});

scenario('Les accents et la casse ne font pas échouer le rapprochement', (check) => {
  check('« yaounde » retrouve « Yaoundé »',
    normalizePlaceName('Yaoundé') === 'yaounde');
  const match = matchRegionAndCity(
    { formattedAddress: 'Avenue Kennedy, yaounde', latitude: 3.87, longitude: 11.52 },
    REFERENCE,
  );
  check('et la ville est bien déduite', match && match.cityId === 'c-yaounde', JSON.stringify(match));
});

scenario('Le nom est cherché comme un MOT, jamais comme une sous-chaîne', (check) => {
  // « Limbe » ne doit pas se reconnaitre dans un mot qui le contient.
  check('« Limbe » est reconnu quand il est le mot',
    addressNamesCity('Down Beach, Limbe, Sud-Ouest', 'Limbe') === true);
  check('mais pas dans « Limbendi »',
    addressNamesCity('Quartier Limbendi', 'Limbe') === false);
  check('un nom vide ne reconnaît rien',
    addressNamesCity('Douala', '') === false);
});

scenario('Sans nom de ville, la plus PROCHE est proposée', (check) => {
  // Un quartier de la périphérie de Douala, sans la nommer.
  const match = matchRegionAndCity(
    { formattedAddress: 'Carrefour Bonabéri', latitude: 4.08, longitude: 9.69 },
    REFERENCE,
  );
  check('la ville la plus proche est retenue', match && match.cityId === 'c-douala', JSON.stringify(match));
  check('et c\'est bien dit', match && match.by === 'nearest');
});

scenario('Au-delà du rayon, rien n\'est prérempli : aucune région devinée', (check) => {
  check('le rayon vaut 60 km', NEAREST_CITY_LIMIT_METRES === 60000);
  // Un point du nord du pays, loin de toute ville du référentiel d'essai.
  const match = matchRegionAndCity(
    { formattedAddress: 'Piste rurale', latitude: 10.6, longitude: 14.3 },
    REFERENCE,
  );
  check('aucune proposition', match === null, JSON.stringify(match));
});

scenario('Une ville sans coordonnées n\'est jamais proposée par distance', (check) => {
  const match = matchRegionAndCity(
    { formattedAddress: 'Lieu-dit', latitude: 6.47, longitude: 12.63 },
    [REFERENCE[6]],
  );
  check('elle est écartée du rapprochement', match === null, JSON.stringify(match));
  // Elle reste rapprochable par son nom.
  const byName = matchRegionAndCity({ formattedAddress: 'Marché de Tibati' }, [REFERENCE[6]]);
  check('mais pas de son nom', byName && byName.cityId === 'c-sans-position', JSON.stringify(byName));
});

scenario('Les entrées absentes ou absurdes ne proposent rien', (check) => {
  check('aucune adresse', matchRegionAndCity(null, REFERENCE) === null);
  check('référentiel vide', matchRegionAndCity({ formattedAddress: 'Douala' }, []) === null);
  check('coordonnées non finies',
    matchRegionAndCity({ formattedAddress: 'x', latitude: Number.NaN, longitude: 9 }, REFERENCE) === null);
  check('coordonnées absentes et nom inconnu',
    matchRegionAndCity({ formattedAddress: 'Quelque part' }, REFERENCE) === null);
});

scenario('Deux villes voisines : la plus précisément nommée gagne', (check) => {
  // Buéa et Limbe sont a 25 km : si l'adresse nomme Limbe, c'est Limbe.
  const match = matchRegionAndCity(
    { formattedAddress: 'Mile 4, Limbe, Sud-Ouest', latitude: 4.03, longitude: 9.2 },
    REFERENCE,
  );
  check('la ville nommée l\'emporte sur la plus proche',
    match && match.cityId === 'c-limbe' && match.by === 'name', JSON.stringify(match));
});

// ---------------------------------------------------------------------------
// Le parcours
// ---------------------------------------------------------------------------

scenario('La saisie de localisation redondante a disparu', (check) => {
  const step1 = read('src/app/(partner)/add-place-step1.tsx');
  check('l\'étape 1 ne demande plus de « Localisation générale »',
    !step1.includes('Localisation générale') || !step1.includes('onChangeText={setLocation}'));
  check('le champ n\'est plus tenu en état', !step1.includes('setLocation('));
  check('ni écrit dans le brouillon', !/location: location\.trim\(\)/.test(step1));
  // Les autres champs de l'étape 1 sont intacts.
  for (const label of ['Nom de l’établissement *', 'E-mail principal *', 'Catégorie', 'Type de lieu']) {
    check(`« ${label} » est toujours là`, step1.includes(label));
  }
});

scenario('Une seule étape de localisation, bâtie sur l\'AddressPicker de C5/C7', (check) => {
  const step2 = read('src/app/(partner)/add-place-step2.tsx');
  check('l\'AddressPicker est réutilisé', step2.includes('<AddressPicker'));
  check('la carte et le champ d\'adresse en double ont disparu',
    !step2.includes('<NativeMap') && !step2.includes('Adresse exacte *'));
  check('la case « utiliser ma position » en double aussi',
    !step2.includes('Utiliser la position choisie sur la carte'));
  check('le référentiel complet est demandé', step2.includes('placesApi.allCities'));
  check('le préremplissage passe par la règle unique', step2.includes('matchRegionAndCity('));
  check('région et ville restent obligatoires',
    step2.includes("'La région est obligatoire.'") && step2.includes("'La ville est obligatoire.'"));
  check('un choix fait à la main n\'est jamais écrasé',
    step2.includes('if (regionValue && cityValue) return;'));
  check('la ville est filtrée par la région choisie',
    step2.includes('city.regionId === regionId'));
  check('un référentiel indisponible se dit, avec « Réessayer »',
    step2.includes('Référentiel indisponible') && step2.includes('Réessayer'));
});

scenario('Le repli sans Google reste praticable, et porte l\'adresse', (check) => {
  const picker = read('src/components/location/AddressPicker.tsx');
  check('un nom de lieu remplace l\'adresse introuvable', picker.includes('Nom du lieu *'));
  check('les coordonnées sont conservées malgré l\'échec', picker.includes('search.manualPosition'));
  check('« Ma position actuelle » existe toujours', picker.includes('useCurrentPosition'));

  const step2 = read('src/app/(partner)/add-place-step2.tsx');
  check('ce nom devient l\'adresse envoyée au serveur',
    step2.includes("address?.formattedAddress || address?.displayName"));
});

scenario('La création envoie bien les coordonnées', (check) => {
  const step4 = read('src/app/(partner)/add-place-step4.tsx');
  check('latitude envoyée', step4.includes('latitude: placeForm.coordinates.latitude'));
  check('longitude envoyée', step4.includes('longitude: placeForm.coordinates.longitude'));
  check('et l\'absence de coordonnées bloque l\'envoi', step4.includes('!placeForm.coordinates'));
  check('la région et la ville partent avec',
    step4.includes('regionId: placeForm.regionId') && step4.includes('cityId: placeForm.cityId'));

  const api = read('src/features/places/places.api.ts');
  check('le contrat d\'entrée porte les deux',
    /CreatePlaceInput \{[^}]*latitude: number; longitude: number;/.test(api));
});

runAll();
