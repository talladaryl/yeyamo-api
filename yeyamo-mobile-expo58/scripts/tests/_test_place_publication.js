/**
 * T2-B 1.1 à 1.6 — les deux parcours de lieu.
 *
 * <p>Constat de Daryl : un partenaire APPROUVÉ ajoute un lieu depuis l'onglet
 * Créer, l'application annonce « enregistré en brouillon, en attente de
 * validation », et il ne se passe plus rien : rien à valider dans la console,
 * rien dans son profil, rien dans Explorer. Et toutes les catégories de lieux
 * d'Explorer affichent 0.</p>
 *
 * <p>Deux causes, et la seconde découle de la première :</p>
 * <ol>
 *   <li>`(partner)/add-place-step4.tsx` envoyait `status: 'DRAFT'` EN DUR, et le
 *       type `CreatePlaceInput` n'autorisait même pas `'PUBLISHED'` ;</li>
 *   <li>depuis l'onglet Créer, l'entrée « Lieu » menait au parcours de
 *       SUGGESTION pour tout le monde, et la section Lieux de la console lit le
 *       catalogue, où une suggestion n'entre jamais.</li>
 * </ol>
 *
 * <p>Et un brouillon n'est visible NULLE PART : les listes publiques filtrent
 * toutes sur `PUBLISHED`, et l'indexeur de découverte n'active que ce qui est
 * publié — d'où les catégories à 0.</p>
 *
 * Exécution :  node scripts/tests/_test_place_publication.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const ADMIN_ROOT = path.join(SERVER_ROOT, 'yeyamo-admin');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

function readAt(root, relative) {
  return fs.readFileSync(path.join(root, relative), 'utf8').replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
const read = (relative) => readAt(PROJECT_ROOT, relative);
const code = (relative) => strip(read(relative));
const serverCode = (relative) => strip(readAt(SERVER_ROOT, relative));
const adminCode = (relative) => strip(readAt(ADMIN_ROOT, relative));

// ---------------------------------------------------------------------------
// 1.1 — une seule entrée « Lieu » à la fois, décidée sur l'état serveur
// ---------------------------------------------------------------------------

scenario('L\'onglet Créer offre « Ajouter un établissement » OU « Suggérer un lieu »', (check) => {
  const choice = code('src/app/(create)/choice.tsx');
  check('les deux libellés existent, au mot près',
    /title: 'Ajouter un établissement'/.test(choice) && /title: 'Suggérer un lieu'/.test(choice));
  check('l\'établissement n\'est offert qu\'au partenaire approuvé',
    /if \(option\.id === 'establishment'\) return canPublishEstablishment &&/.test(choice));
  check('la suggestion n\'est offerte qu\'aux autres',
    /if \(option\.id === 'place'\) return !canPublishEstablishment &&/.test(choice));
  check('la décision vient de l\'état serveur, pas du magasin local',
    /partnerAccess\.canUsePartnerFeatures/.test(choice));
  check('l\'établissement ouvre le parcours de publication',
    /establishment: '\/\(partner\)\/add-place-step1'/.test(choice));
  check('la suggestion ouvre le parcours de modération',
    /place: '\/\(create\)\/suggest-place-step1'/.test(choice));
});

// ---------------------------------------------------------------------------
// 1.2 — publication immédiate
// ---------------------------------------------------------------------------

scenario('L\'application ne décide plus de la visibilité d\'un établissement', (check) => {
  const api = code('src/features/places/places.api.ts');
  check('le statut a disparu du contrat', !/status: 'DRAFT' \| 'PENDING'/.test(api));
  const step4 = code('src/app/(partner)/add-place-step4.tsx');
  check('et de la charge utile', !/status: 'DRAFT'/.test(step4));
  // Le mot « brouillon » subsiste ailleurs dans l'écran, à propos du brouillon
  // LOCAL des champs éditoriaux : c'est une autre chose, et c'est exact.
  check('l\'alerte de confirmation ne parle plus de brouillon',
    !/Alert\.alert\('[^']*',\s*'[^']*brouillon/.test(step4));
  check('il annonce la publication', /Établissement publié/.test(step4));
});

scenario('Le serveur publie, et lui seul', (check) => {
  const service = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceService.java');
  check('un acteur partenaire publie', /place\.setStatus\(PlaceStatus\.PUBLISHED\);/.test(service));
  check('le lieu est rattaché à son partenaire', /place\.setClaimed\(true\);/.test(service));
  check('les trois contrôles d\'accès restent la seule porte',
    /PARTNER_NOT_FOUND/.test(service) && /PARTNER_FORBIDDEN/.test(service) && /PARTNER_NOT_APPROVED/.test(service));
});

// ---------------------------------------------------------------------------
// 1.3 — la suggestion
// ---------------------------------------------------------------------------

scenario('La suggestion annonce une modération, sans emoji', (check) => {
  const review = read('src/app/(create)/suggest-place-review.tsx');
  check('le message demandé, au mot près',
    /Merci ! Votre suggestion sera examinée par l’équipe YeYamo\./.test(review));
  check('aucun emoji', !/[\u{1F300}-\u{1FAFF}]|[\u{2600}-\u{27BF}]/u.test(review));
  check('une icône Feather à la place', /library="feather" name="map-pin"/.test(review));
  check('l\'auteur peut voir ses suggestions', /\/\(profile\)\/place-suggestions/.test(review));
});

// ---------------------------------------------------------------------------
// 1.4 — la console
// ---------------------------------------------------------------------------

scenario('La console a enfin un écran pour les suggestions', (check) => {
  const api = adminCode('features/place-suggestions/api/place-suggestions-api.ts');
  check('elle lit la route de modération', /\/api\/v1\/admin\/place-suggestions/.test(api));
  check('elle sait publier', /\/approve`, jsonRequest\("PATCH"/.test(api));
  check('elle sait refuser', /\/reject`, jsonRequest\("PATCH", \{ reason \}\)/.test(api));

  const page = adminCode('features/place-suggestions/components/place-suggestions-page.tsx');
  check('« Publier » et « Refuser » sont offerts',
    /\n\s*Publier\n\s*<\/button>/.test(page) && /\n\s*Refuser\n\s*<\/button>/.test(page));
  check('le motif de refus est obligatoire', /reason\.trim\(\)\.length < 5/.test(page));
  check('publier exige la correspondance avec le référentiel',
    /!categoryId \|\| !regionId \|\| !cityId/.test(page));
  check('les photos et le point sont consultables',
    /openstreetmap\.org/.test(page) && /Photos/.test(page));

  const config = adminCode('lib/admin-config.ts');
  check('la section est déclarée pour les bons rôles',
    /href: "\/admin\/place-suggestions",\n\s*roles: \["SUPER_ADMIN", "ADMIN", "MODERATOR"\]/.test(config));
});

// ---------------------------------------------------------------------------
// 1.6 — le rattrapage
// ---------------------------------------------------------------------------

scenario('Le rattrapage publie les brouillons laissés par l\'ancien comportement', (check) => {
  const backfill = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/event/PartnerPlacePublicationBackfill.java');
  check('il ne touche que les brouillons', /findByStatus\(PlaceStatus\.DRAFT\)/.test(backfill));
  check('il exige un partenaire approuvé AUJOURD\'HUI', /partner != null && partner\.isApproved\(\)/.test(backfill));
  check('il republie pour réindexer', /events\.publishUpdated\(saved\)/.test(backfill));
  check('il ne part qu\'une fois', /marks\.existsById\(RUN_ID\)/.test(backfill));
  check('une proposition en attente n\'est jamais publiée à la place d\'un humain',
    /place\.getStatus\(\) != PlaceStatus\.DRAFT\) return false/.test(backfill));
});

runAll();
