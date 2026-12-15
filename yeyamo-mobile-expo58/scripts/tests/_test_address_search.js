/**
 * C5 K3 — la recherche d'adresse.
 *
 * <p>Tourne contre le VRAI `features/geo/geo.api.ts` et le VRAI moteur
 * `features/geo/addressSearch.ts`. Seuls le transport HTTP et l'horloge sont
 * des doublures, pour que le test soit deterministe.</p>
 *
 * <p>Ce que ce harnais protege, c'est la facture : chaque appel part chez un
 * fournisseur payant. Trois caracteres minimum, une seule requete par pause de
 * frappe, un seul jeton de session par recherche.</p>
 *
 * Execution :  node scripts/tests/_test_address_search.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner, nativeInfo } = require('./_test_bootstrap');

// ─── Transport : on capture ce qui serait envoye au serveur ──────────────────
const calls = [];
let nextResponse = () => [];

registerStub('@/services/api/client', {
  __esModule: true,
  async apiGet(url, config) {
    calls.push({ url, params: config && config.params });
    return nextResponse(url, config);
  },
});

// ─── L'etat reel du telephone (C5b) ─────────────────────────────────────────
// Hermes n'expose pas l'objet global `crypto`, et `expo-crypto` est un module
// natif absent sous Node. Les jetons de session sortent donc du VRAI repli de
// `utils/id.ts` : c'est exactement le chemin qui plantait en Expo Go.
delete globalThis.crypto;
registerStub('expo-crypto', {
  __esModule: true,
  randomUUID() { throw new Error('ExpoCrypto native module is not available'); },
});

const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

const geo = require(PROJECT_ROOT + '/src/features/geo/geo.api.ts');
const { createAddressSearch, ADDRESS_SEARCH_DEBOUNCE_MS } =
  require(PROJECT_ROOT + '/src/features/geo/addressSearch.ts');

// ─── Horloge manuelle ────────────────────────────────────────────────────────
function createClock() {
  let pending = [];
  let id = 0;
  return {
    schedule(callback, delayMs) { pending.push({ id: ++id, callback, delayMs }); return id; },
    cancel(handle) { pending = pending.filter((entry) => entry.id !== handle); },
    /** Fait expirer tout ce qui attend, dans l'ordre. */
    async tick() {
      const due = pending;
      pending = [];
      for (const entry of due) entry.callback();
      await Promise.resolve();
      await Promise.resolve();
    },
    get waiting() { return pending.length; },
  };
}

function engine(overrides = {}) {
  const clock = createClock();
  const search = createAddressSearch({
    schedule: clock.schedule,
    cancel: clock.cancel,
    describeError: (error) => (error && error.message) || 'erreur',
    ...overrides,
  });
  return { clock, search };
}

const suggestion = (placeId, mainText, secondaryText) => ({
  placeId, description: `${mainText}, ${secondaryText}`, mainText, secondaryText,
});

const { scenario, runAll } = createRunner();

// ─── 1. Le plancher de trois caracteres ──────────────────────────────────────
scenario('Moins de trois caracteres : aucun appel, aucune minuterie', async (check) => {
  calls.length = 0;
  const { clock, search } = engine();
  search.setInput('Ba');
  check('rien n\'est programme', clock.waiting === 0, `attendait 0, recu ${clock.waiting}`);
  await clock.tick();
  check('aucun appel reseau', calls.length === 0, `${calls.length} appel(s)`);
  check('aucune recherche en cours', search.getState().isSearching === false);
  check('la liste est vide', search.getState().suggestions.length === 0);

  // Le client lui-meme refuse d'envoyer une requete trop courte.
  check('geo.api refuse deux caracteres', (await geo.searchAddresses('Ba', 'session-x')).length === 0);
  check('toujours aucun appel', calls.length === 0, `${calls.length} appel(s)`);
});

// ─── 2. Une frappe rapide ne paie qu'une fois ────────────────────────────────
scenario('Une seule requete pour une frappe rapide, avec la derniere saisie', async (check) => {
  calls.length = 0;
  nextResponse = () => [suggestion('ChIJ1', 'Bastos', 'Yaounde')];
  const { clock, search } = engine();
  search.setInput('Bas');
  search.setInput('Bast');
  search.setInput('Bastos');
  check('une seule minuterie en attente', clock.waiting === 1, `recu ${clock.waiting}`);
  check('la pause est de 300 ms', ADDRESS_SEARCH_DEBOUNCE_MS === 300);
  check('la recherche est annoncee', search.getState().isSearching === true);
  await clock.tick();
  check('un seul appel', calls.length === 1, `${calls.length} appel(s)`);
  check('sur la route geo', calls[0].url === '/geo/autocomplete', calls[0].url);
  check('avec la derniere saisie', calls[0].params.input === 'Bastos', JSON.stringify(calls[0].params));
  check('une suggestion recue', search.getState().suggestions.length === 1);
  check('la recherche est finie', search.getState().isSearching === false);
});

// ─── 3. Le jeton de session ──────────────────────────────────────────────────
scenario('Un jeton pour toute la recherche, renouvele apres le choix', async (check) => {
  calls.length = 0;
  nextResponse = (url) => (url.startsWith('/geo/place/')
    ? { placeId: 'ChIJ1', formattedAddress: 'Rue 1.234, Yaounde', displayName: 'Bastos', latitude: 3.89, longitude: 11.52 }
    : [suggestion('ChIJ1', 'Bastos', 'Yaounde')]);
  const { clock, search } = engine();

  search.setInput('Bastos');
  await clock.tick();
  const firstToken = calls[0].params.sessionToken;
  search.setInput('Bastos m');
  await clock.tick();
  check('le meme jeton sur chaque frappe', calls[1].params.sessionToken === firstToken,
    `${calls[1].params.sessionToken} != ${firstToken}`);

  await search.select(suggestion('ChIJ1', 'Bastos', 'Yaounde'));
  const resolution = calls[calls.length - 1];
  check('la resolution clot la meme session', resolution.params.sessionToken === firstToken,
    JSON.stringify(resolution.params));
  check('la route porte le placeId', resolution.url === '/geo/place/ChIJ1', resolution.url);

  search.setInput('Akwa');
  await clock.tick();
  check('la recherche suivante ouvre une autre session',
    calls[calls.length - 1].params.sessionToken !== firstToken);
});

// ─── 4. Le choix, puis « Changer » ───────────────────────────────────────────
scenario('Le choix remplit l\'adresse, Changer repart de zero', async (check) => {
  calls.length = 0;
  nextResponse = () => ({ placeId: 'ChIJ1', formattedAddress: 'Rue 1.234, Yaounde', displayName: 'Bastos', latitude: 3.89, longitude: 11.52 });
  const { search } = engine();
  await search.select(suggestion('ChIJ1', 'Bastos', 'Yaounde'));
  const chosen = search.getState();
  check('l\'adresse est retenue', chosen.address && chosen.address.formattedAddress === 'Rue 1.234, Yaounde');
  check('la position est retenue', chosen.address.latitude === 3.89 && chosen.address.longitude === 11.52);
  check('la liste est refermee', chosen.suggestions.length === 0);
  check('la saisie est videe', chosen.input === '');

  search.clear();
  check('Changer efface l\'adresse', search.getState().address === null);
  check('Changer efface la liste', search.getState().suggestions.length === 0);
});

// ─── 5. Position actuelle ────────────────────────────────────────────────────
scenario('Ma position actuelle passe par la route inverse du serveur', async (check) => {
  calls.length = 0;
  nextResponse = () => ({ placeId: 'ChIJ9', formattedAddress: 'Akwa, Douala', displayName: 'Akwa', latitude: 4.05, longitude: 9.7 });
  const { search } = engine();
  await search.useCurrentPosition({ latitude: 4.05, longitude: 9.7 });
  check('un seul appel', calls.length === 1, `${calls.length} appel(s)`);
  check('sur la route inverse', calls[0].url === '/geo/reverse', calls[0].url);
  check('avec les coordonnees', calls[0].params.latitude === 4.05 && calls[0].params.longitude === 9.7);
  check('l\'adresse est retenue', search.getState().address.displayName === 'Akwa');
  check('plus rien ne charge', search.getState().isResolving === false);
});

// ─── 6. La position connue oriente les resultats, jamais journalisee ─────────
scenario('La position connue est envoyee comme biais, pas autrement', async (check) => {
  calls.length = 0;
  nextResponse = () => [];
  const withoutPosition = engine();
  withoutPosition.search.setInput('Bastos');
  await withoutPosition.clock.tick();
  check('sans position : aucune coordonnee envoyee',
    calls[0].params.latitude === undefined && calls[0].params.longitude === undefined,
    JSON.stringify(calls[0].params));

  calls.length = 0;
  const withPosition = engine({ position: () => ({ latitude: 3.87, longitude: 11.52 }) });
  withPosition.search.setInput('Bastos');
  await withPosition.clock.tick();
  check('avec position : elle oriente la recherche',
    calls[0].params.latitude === 3.87 && calls[0].params.longitude === 11.52,
    JSON.stringify(calls[0].params));
});

// ─── 7. Une reponse en retard ne remplace pas la bonne ───────────────────────
scenario('Une reponse en retard est ignoree', async (check) => {
  calls.length = 0;
  const resolvers = [];
  const { clock, search } = engine({
    search: () => new Promise((resolve) => { resolvers.push(resolve); }),
  });
  search.setInput('Bas ancien');
  await clock.tick();
  search.setInput('Bas recent');
  await clock.tick();
  check('deux requetes lancees', resolvers.length === 2, `${resolvers.length}`);

  resolvers[1]([suggestion('ChIJ-recent', 'Recent', 'Douala')]);
  await Promise.resolve();
  await Promise.resolve();
  resolvers[0]([suggestion('ChIJ-ancien', 'Ancien', 'Douala')]);
  await Promise.resolve();
  await Promise.resolve();
  const shown = search.getState().suggestions;
  check('la derniere reponse reste affichee', shown.length === 1 && shown[0].placeId === 'ChIJ-recent',
    JSON.stringify(shown));
});

// ─── 8. L'echec est explique, pas masque ─────────────────────────────────────
scenario('Un refus du serveur donne un message et vide la liste', async (check) => {
  calls.length = 0;
  const { clock, search } = engine({
    search: async () => { throw new Error('Trop de recherches d’adresse.'); },
  });
  search.setInput('Bastos');
  await clock.tick();
  const state = search.getState();
  check('un message est pose', state.error === 'Trop de recherches d’adresse.', String(state.error));
  check('la liste est vide', state.suggestions.length === 0);
  check('plus rien ne charge', state.isSearching === false);
});

// ─── 9. Le contrat de reponse du serveur ─────────────────────────────────────
scenario('Une reponse incomplete du serveur ne casse pas l\'ecran', async (check) => {
  calls.length = 0;
  nextResponse = () => [
    { placeId: 'ChIJ1', description: 'Bastos, Yaounde' },
    { description: 'sans identifiant' },
    null,
  ];
  const suggestions = await geo.searchAddresses('Bastos', 'session-x');
  check('seules les suggestions utilisables restent', suggestions.length === 1, `${suggestions.length}`);
  check('le libelle principal est comble', suggestions[0].mainText === 'Bastos, Yaounde', suggestions[0].mainText);
  check('le libelle secondaire est une chaine', suggestions[0].secondaryText === '');

  nextResponse = () => ({ placeId: 'ChIJ1', formattedAddress: 'Bastos' });
  let refused = false;
  try { await geo.resolveAddress('ChIJ1', 'session-x'); } catch { refused = true; }
  check('une adresse sans position est refusee', refused);
});

// ─── 10. Le jeton de session sous Hermes (C5b) ──────────────────────────────
scenario('Le jeton de session est un UUID v4, meme sans `crypto` global', async (check) => {
  calls.length = 0;
  nextResponse = () => [];
  check('l\'etat du test est bien celui de Hermes', typeof globalThis.crypto === 'undefined',
    String(typeof globalThis.crypto));

  // Le defaut constate : cet appel levait « Property 'crypto' doesn't exist »
  // avant meme que l'ecran ne s'affiche.
  let thrown = null;
  let token = null;
  try { token = geo.createAddressSessionToken(); } catch (error) { thrown = error; }
  check('aucune exception a la creation du jeton', thrown === null, String(thrown && thrown.message));
  check('le jeton est un UUID v4', UUID_V4.test(String(token)), String(token));

  // Et le meme chemin, parcouru par le moteur comme a l'ouverture de l'ecran.
  const first = engine();
  first.search.setInput('Bastos');
  await first.clock.tick();
  const sent = calls[0].params.sessionToken;
  check('le jeton envoye au serveur est un UUID v4', UUID_V4.test(String(sent)), String(sent));

  calls.length = 0;
  const second = engine();
  second.search.setInput('Bastos');
  await second.clock.tick();
  check('deux recherches ouvrent deux sessions distinctes',
    calls[0].params.sessionToken !== sent, `${calls[0].params.sessionToken} == ${sent}`);
});

// ─── 11. C7 3.5 : la position est gardee quand l'adresse inverse echoue ──────
scenario('Ma position actuelle : un refus du serveur ne fait pas perdre la position', async (check) => {
  const { search } = engine({
    describe: async () => {
      const refusal = new Error('Recherche d\u2019adresse momentan\u00e9ment indisponible.');
      refusal.status = 503;
      refusal.code = 'MAPS_UNAVAILABLE';
      throw refusal;
    },
  });

  await search.useCurrentPosition({ latitude: 4.05, longitude: 9.7 });
  const state = search.getState();

  check('aucune adresse resolue', state.address === null);
  check('la position est CONSERVEE',
    Boolean(state.manualPosition) && state.manualPosition.latitude === 4.05 && state.manualPosition.longitude === 9.7,
    JSON.stringify(state.manualPosition));
  check('le message explique la panne', String(state.error).includes('indisponible'), String(state.error));
  check('plus rien ne charge', state.isResolving === false);
  check('aucune suggestion affichee', state.suggestions.length === 0);
});

scenario('Quand l\'adresse inverse reussit, rien ne change', async (check) => {
  const { search } = engine({
    describe: async () => ({ placeId: 'ChIJ9', formattedAddress: 'Akwa, Douala', displayName: 'Akwa', latitude: 4.05, longitude: 9.7 }),
  });

  await search.useCurrentPosition({ latitude: 4.05, longitude: 9.7 });
  const state = search.getState();

  check('l\'adresse est resolue', state.address && state.address.displayName === 'Akwa');
  check('aucun repli manuel', state.manualPosition === null);
  check('aucune erreur', state.error === null);
});

scenario('« Changer » efface aussi la position du repli', async (check) => {
  const { search } = engine({
    describe: async () => { throw new Error('indisponible'); },
  });

  await search.useCurrentPosition({ latitude: 4.05, longitude: 9.7 });
  check('le repli est en place', search.getState().manualPosition !== null);

  search.clear();
  const state = search.getState();
  check('la position du repli est effacee', state.manualPosition === null);
  check('l\'erreur est effacee', state.error === null);
  check('la saisie est vierge', state.input === '');
});

runAll((check) => {
  check('le plancher de saisie est bien de trois caracteres', geo.MIN_ADDRESS_QUERY_LENGTH === 3);
  nativeInfo('');
});
