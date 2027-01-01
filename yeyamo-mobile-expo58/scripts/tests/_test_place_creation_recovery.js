/**
 * F0.2 — la création d'un lieu survit à l'expiration du délai.
 *
 * <p><strong>Ce que la production a montré (28/12, « Falaise À »).</strong></p>
 * <pre>
 *   12:03:31  POST /api/v1/places part
 *   12:03:47  le mobile abandonne — délai client de 15 s (client.ts:237)
 *   12:03:49  la passerelle répond 503, après 18 140 ms
 *   12:03:50  place-service CRÉE le lieu, PUBLISHED
 *   12:03:56  second essai : 500 (violation d'unicité concurrente)
 *   12:04:04+ trois essais : 409 PLACE_SLUG_EXISTS
 * </pre>
 * <p>La personne a vu « Création impossible » quatre fois pour un lieu qui
 * existait depuis le premier appel.</p>
 *
 * <p><strong>La cause, et l'hypothèse écartée.</strong> La consigne cherchait
 * l'erreur dans « l'étape qui suit la création ». Il n'y en a pas :
 * `add-place-step4.tsx:58-80` fait UN SEUL appel, les médias dans le corps. La
 * cause est l'écart entre le délai client (15 s) et la durée serveur (19 s), elle-
 * même due aux vérifications de propriété des médias faites une par une.</p>
 *
 * Exécution :  node scripts/tests/_test_place_creation_recovery.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('F0.2 — reprise après expiration');

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, 'src', relative), 'utf8');
}
function readServer(relative) {
  return fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8');
}
/** La source sans ses commentaires — ancrée au début de ligne, voir W.2. */
function code(source) {
  return source
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

scenario('Chaque envoi porte une clé de tentative, et la reprise la réutilise', (check) => {
  const api = code(read('features/places/places.api.ts'));

  /*
   * G0.3 — la règle a été RESSERRÉE, pas relâchée. Elle disait « une fois par
   * APPEL » ; c'était précisément le défaut de R19, parce que deux appuis sont
   * deux appels et donc deux clés, donc deux lieux. Elle dit maintenant « une
   * fois par SOUMISSION » : la clé vient de l'appelant, et le tirage sur place
   * n'est plus qu'un repli pour les appels sans formulaire. Les deux moitiés
   * sont vérifiées, pour qu'aucune ne puisse disparaître.
   */
  check('la clé de l’appelant est préférée au tirage sur place',
    /const idempotencyKey = input\.idempotencyKey \?\? createIdempotencyKey\(\);/.test(api));
  check('le contrat accepte la clé', /idempotencyKey\?: string;/.test(api));
  check('la clé ne part pas dans le corps',
    /const \{ idempotencyKey: _ignored, \.\.\.body \} = input;/.test(api)
      && /apiPost<BackendPlace>\('\/places', body,/.test(api));
  check('elle part dans l\'en-tête', /'Idempotency-Key': idempotencyKey/.test(api));
  // Si elle changeait entre l'envoi et la vérification, la vérification ne
  // trouverait rien — et un nouvel envoi créerait un doublon.
  check('la reprise réutilise LA MÊME clé',
    /findCreatedPlace\(input\.partnerId, idempotencyKey\)/.test(api));
  check('la reprise est une LECTURE, jamais un envoi',
    /apiGet<BackendPlace>\(\s*`\/places\/by-idempotency-key\//.test(api));
  check('aucun second POST dans la reprise',
    (api.match(/apiPost<BackendPlace>\('\/places'/g) ?? []).length === 1);
});

scenario('La reprise ne se déclenche que si l\'écriture a PU avoir lieu', (check) => {
  const api = code(read('features/places/places.api.ts'));

  check('le délai dépassé déclenche la reprise', /ECONNABORTED/.test(api) && /ETIMEDOUT/.test(api));
  check('la coupure réseau aussi', /ERR_NETWORK/.test(api));
  check('les abandons de passerelle aussi', /status === 502 \|\| status === 503 \|\| status === 504/.test(api));

  // Un refus franc n'a rien écrit : tenter une lecture y serait du bruit.
  for (const franc of ['400', '403', '409', '422']) {
    check(`un ${franc} ne déclenche pas la reprise`,
      !new RegExp(`status === ${franc}`).test(api));
  }
});

scenario('Le serveur offre la route de lecture, réservée au propriétaire', (check) => {
  const controller = readServer('place-service/src/main/java/com/yeyamo_mobile/api/place_service/controller/PlaceController.java');
  const service = readServer('place-service/src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceService.java');

  check('la route existe en GET', /@GetMapping\("\/by-idempotency-key\/\{key\}"\)/.test(controller));
  check('l\'en-tête est accepté à la création', /Idempotency-Key/.test(controller));
  check('la lecture vérifie le propriétaire', /findByIdempotencyKeyAuthorized/.test(service));
  // Même règle qu'en AP 2.1 b : le refus ne dit jamais qu'une ressource existe.
  check('le refus est un 404 dans tous les cas',
    /PLACE_NOT_FOUND[\s\S]{0,160}HttpStatus\.NOT_FOUND/.test(service));
});

scenario('Les 19 secondes : les vérifications partent ensemble', (check) => {
  // Dépouillée : sinon les commentaires s'intercalent entre les motifs cherchés.
  const client = code(readServer('place-service/src/main/java/com/yeyamo_mobile/api/place_service/client/MediaOwnershipClient.java'));

  check('les appels sont parallèles', /newVirtualThreadPerTaskExecutor/.test(client));
  check('un délai global borne l\'ensemble', /OVERALL_TIMEOUT/.test(client));
  check('le délai de connexion est explicite', /connectTimeout\(Duration\.ofSeconds\(2\)\)/.test(client));
  check('celui de lecture aussi', /setReadTimeout\(Duration\.ofSeconds\(3\)\)/.test(client));
  // Aucun contrôle relâché : les quatre conditions sont les mêmes.
  check('la propriété est toujours vérifiée', /ownerUserId\.equals\(summary\.ownerId\(\)\)/.test(client));
  check('le type aussi', /DISPLAYABLE_TYPES\.contains/.test(client));
  check('la visibilité aussi', /"PUBLIC"\.equals\(summary\.visibility\(\)\)/.test(client));
  check('un dépassement reste un refus FERMÉ', /isCancelled\(\)[\s\S]{0,300}throw unavailable\(\)/.test(client));
});

scenario('Le même défaut est corrigé partout ailleurs', (check) => {
  /*
   * F0.2, recherche du même défaut. Quatre autres services vérifiaient la
   * propriété des médias par une boucle séquentielle, avec le même délai de
   * lecture de trois secondes et aucun délai de connexion : la création d'un
   * événement avec sa galerie, celle d'une publication, celle d'une œuvre et
   * celle d'une offre illustrée. Chacun pouvait dépasser le délai que
   * l'application mobile s'accorde, exactement comme la création d'un lieu.
   */
  const clients = {
    'événement': 'event-service/src/main/java/com/yeyamo_mobile/api/event_service/partner/MediaOwnershipClient.java',
    'publication': 'content-service/src/main/java/com/yeyamo_mobile/api/content_service/infrastructure/client/MediaOwnershipClient.java',
    'œuvre': 'catalog-service/src/main/java/com/yeyamo_mobile/api/catalog_service/infrastructure/client/MediaOwnershipClient.java',
    'offre': 'booking-service/src/main/java/com/yeyamo_mobile/api/booking_service/infrastructure/client/OfferMediaClient.java',
  };

  for (const [quoi, chemin] of Object.entries(clients)) {
    // Dépouillée : sinon les commentaires s'intercalent entre les motifs cherchés.
    const source = code(readServer(chemin));
    check(quoi + ' : les appels partent ensemble', /newVirtualThreadPerTaskExecutor/.test(source));
    check(quoi + ' : un délai global borne l\'ensemble', /OVERALL_TIMEOUT/.test(source));
    check(quoi + ' : le délai de connexion est explicite', /connectTimeout\(Duration\.ofSeconds\(2\)\)/.test(source));
    check(quoi + ' : un dépassement reste un refus FERMÉ', /isCancelled\(\)[\s\S]{0,300}throw unavailable\(\)/.test(source));
    check(quoi + ' : plus aucune boucle séquentielle sur les médias', !/for \(UUID mediaId :/.test(source));
  }
});

scenario('Plus aucun message de remplissage sur ce parcours', (check) => {
  const errors = require('./_i18n_phrase').FR.errors.server;

  // errors.ts:518 rendait « Cette action n'est pas disponible » pour
  // PLACE_SLUG_EXISTS : le code ÉTAIT connu, sa traduction était un bouche-trou.
  check('PLACE_SLUG_EXISTS dit quelque chose d\'utile',
    /Un lieu porte déjà cette adresse web/.test(errors.PLACE_SLUG_EXISTS));
  check('le nouveau code de conflit est traduit',
    /Ouvrez « Mes lieux »/.test(errors.PLACE_ALREADY_EXISTS));
  for (const [codeName, fragment] of [
    ['CITY_REGION_MISMATCH', 'n’appartient pas à la région'],
    ['COUNTRY_REGION_MISMATCH', 'ne correspond pas à la région'],
    ['DISTRICT_CITY_MISMATCH', 'n’appartient pas à la ville'],
  ]) {
    check(`${codeName} est traduit`, errors[codeName].includes(fragment));
  }
});

/**
 * Le garde-fou : le nombre de traductions de remplissage ne peut que DESCENDRE.
 *
 * <p>Il en reste 33, toutes sur des codes que seule la console d'administration
 * peut recevoir (CATALOG_*, CATEGORY_*, REGION_*, REVIEWER_*, TRUST_*, SETTING_*…).
 * Aucune n'est atteignable depuis l'application. Le plafond empêche d'en ajouter
 * une nouvelle sans y penser.</p>
 */
scenario('Le nombre de traductions de remplissage ne remonte pas', (check) => {
  const errors = require('./_i18n_phrase').FR.errors.server;
  const placeholders = Object.values(errors).filter(v => v === "Cette action n'est pas disponible.").length;

  check('le plafond est tenu', placeholders <= 33, `${placeholders} bouche-trous`);
  // Et aucun code du parcours mobile n'en porte.
  for (const reachable of ['PLACE_SLUG_EXISTS', 'CITY_REGION_MISMATCH',
    'COUNTRY_REGION_MISMATCH', 'DISTRICT_CITY_MISMATCH', 'PLACE_PROTECTED_FIELD']) {
    check(`${reachable} n'est plus un bouche-trou`,
      !errors[reachable].startsWith('Cette action'));
  }
});

runAll();
