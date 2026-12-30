/**
 * G0.3 — deux appuis rapides envoient LA MEME cle de tentative.
 *
 * <p><strong>La cause racine.</strong> `placesApi.createPlace` tirait la cle
 * elle-meme, a chaque appel : `const idempotencyKey = createIdempotencyKey();`.
 * Deux appuis sur « Enregistrer le lieu » partaient donc avec deux cles
 * differentes. La porte d'idempotence du serveur s'appuie sur
 * `(partner_id, idempotency_key)` : elle y voyait deux tentatives legitimes, et
 * creait deux lieux. C'est R19.</p>
 *
 * <p><strong>Le bouton desactive ne suffisait pas.</strong> `Button` se
 * desactive bien pendant l'envoi (`inactive = disabled || isLoading`), mais
 * `isPublishing` est un ETAT : `setIsPublishing(true)` ne prend effet qu'au
 * rendu suivant. Deux appuis dans la meme image franchissaient tous les deux la
 * porte. La garde est donc un `useRef`, qui change de valeur immediatement.</p>
 *
 * <p><strong>Les deux moities se verifient differemment.</strong> La cle est
 * verifiee en CONDUISANT le vrai module d'API derriere un transport simule : on
 * lit l'en-tete `Idempotency-Key` reellement envoye. L'ecran, lui, est un
 * `.tsx` -- que ce harnais ne sait pas charger -- donc ses quatre gestes sont
 * verifies sur sa source, commentaires retires.</p>
 *
 * Execution :  node scripts/tests/_test_place_create_idempotency_key.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { apiClient, createRunner, ok, registerStub } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('PlaceCreateIdempotencyKeyIsStablePerSubmissionTest');

// `places.api.ts` touche la chaine de medias, qui importe un module natif.
registerStub('expo-image-manipulator', {
  manipulateAsync: async () => ({ uri: 'file:///x.jpg', width: 10, height: 10 }),
  SaveFormat: { JPEG: 'jpeg' },
});

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
const code = (relative) => strip(read(relative));

const { placesApi, createPlaceInputKeys } = (() => {
  const module = require(PROJECT_ROOT + '/src/features/places/places.api.ts');
  return { placesApi: module.placesApi, createPlaceInputKeys: Object.keys(module) };
})();

/** Les en-tetes et les corps vus par le transport, dans l'ordre. */
const sent = [];
apiClient.defaults.adapter = (config) => {
  sent.push({
    url: String(config.url || ''),
    method: String(config.method || '').toLowerCase(),
    key: (config.headers && (config.headers['Idempotency-Key'] || config.headers['idempotency-key'])) || null,
    body: config.data,
  });
  return Promise.resolve(ok(config, { id: 'place-1', name: 'Falaise' }));
};

const INPUT = {
  partnerId: 'd37633a9-3547-461a-9c93-b40b49f0649c',
  categoryId: 3,
  regionId: 7,
  cityId: '11111111-1111-1111-1111-111111111111',
  name: 'Falaise',
  latitude: 2.94,
  longitude: 9.91,
  address: 'Route de la plage',
  media: [{ mediaId: 'm1', type: 'IMAGE', displayOrder: 0 }],
};

scenario('Deux appuis avec la meme cle envoient la meme cle', async (check) => {
  sent.length = 0;
  const key = 'mobile-soumission-unique';
  await placesApi.createPlace({ ...INPUT, idempotencyKey: key });
  await placesApi.createPlace({ ...INPUT, idempotencyKey: key });

  const creations = sent.filter((call) => call.url === '/places' && call.method === 'post');
  check('les deux envois sont bien partis', creations.length === 2, String(creations.length));
  check('le premier porte la cle', creations[0] && creations[0].key === key, String(creations[0] && creations[0].key));
  check('le second porte LA MEME cle', creations[1] && creations[1].key === key,
    String(creations[1] && creations[1].key));
});

scenario('Sans cle fournie, le repli en tire une neuve a chaque appel', async (check) => {
  sent.length = 0;
  await placesApi.createPlace({ ...INPUT });
  await placesApi.createPlace({ ...INPUT });

  const creations = sent.filter((call) => call.url === '/places' && call.method === 'post');
  check('deux envois', creations.length === 2);
  /*
   * C'est le comportement d'AVANT, conserve volontairement pour les appels qui
   * n'ont pas de formulaire derriere eux. Ce scenario existe pour qu'on voie,
   * noir sur blanc, que c'est bien ce repli qui produisait deux lieux quand
   * l'ecran s'en remettait a lui.
   */
  check('les cles different', creations[0].key !== creations[1].key,
    `${creations[0].key} / ${creations[1].key}`);
  check('chaque cle est bien formee', /^mobile-\d+-[a-z0-9]+$/.test(String(creations[0].key)),
    String(creations[0].key));
});

scenario('La cle ne fuit pas dans le corps de la requete', async (check) => {
  sent.length = 0;
  await placesApi.createPlace({ ...INPUT, idempotencyKey: 'mobile-abc' });

  const creation = sent.find((call) => call.url === '/places' && call.method === 'post');
  const body = typeof creation.body === 'string' ? JSON.parse(creation.body) : creation.body;
  check('le corps ne porte pas la cle', !('idempotencyKey' in body), Object.keys(body).join(','));
  // Les champs du contrat, eux, sont bien la.
  check('le corps porte le partenaire et le nom',
    body.partnerId === INPUT.partnerId && body.name === INPUT.name);
  check('le corps porte la galerie', Array.isArray(body.media) && body.media.length === 1);
});

scenario('L’ecran tire la cle UNE fois par soumission et la remet a zero au succes', (check) => {
  const screen = code('src/app/(partner)/add-place-step4.tsx');
  check('la cle vit dans un useRef',
    /const submissionKey = useRef<string \| null>\(null\);/.test(screen));
  check('elle n’est tiree que si elle n’existe pas encore',
    /if \(!submissionKey\.current\) \{\s*submissionKey\.current = createIdempotencyKey\(\);/.test(screen));
  check('elle est passee a createPlace',
    /idempotencyKey: submissionKey\.current,/.test(screen));
  check('elle est remise a zero apres un succes',
    /submissionKey\.current = null;/.test(screen));
  // Elle NE doit PAS etre remise a zero dans le `finally` : un echec garde la
  // meme tentative, c'est tout l'interet.
  check('elle n’est pas remise a zero dans le finally',
    !/finally \{[\s\S]{0,200}submissionKey\.current = null;/.test(screen));
});

scenario('L’ecran refuse le second appui AVANT le rendu suivant', (check) => {
  const screen = code('src/app/(partner)/add-place-step4.tsx');
  check('une garde synchrone existe', /const inFlight = useRef\(false\);/.test(screen));
  check('elle refuse en entree de handlePublish',
    /handlePublish = async \(\) => \{\s*if \(inFlight\.current\) \{\s*return;/.test(screen));
  check('elle est levee avant l’envoi', /inFlight\.current = true;/.test(screen));
  check('elle est relachee dans le finally',
    /finally \{\s*inFlight\.current = false;/.test(screen));
  check('le bouton est aussi desactive pendant l’envoi',
    /loading=\{isPublishing\} disabled=\{isPublishing\}/.test(screen));
});

scenario('Le module d’API ne tire plus la cle sans regarder l’appelant', (check) => {
  const api = code('src/features/places/places.api.ts');
  check('la cle de l’appelant est preferee',
    /const idempotencyKey = input\.idempotencyKey \?\? createIdempotencyKey\(\);/.test(api));
  check('le contrat accepte la cle', /idempotencyKey\?: string;/.test(api));
  check('la reprise reutilise la meme cle',
    /findCreatedPlace\(input\.partnerId, idempotencyKey\)/.test(api));
  check('le module exporte bien son api', createPlaceInputKeys.includes('placesApi'),
    createPlaceInputKeys.join(','));
});

runAll();
