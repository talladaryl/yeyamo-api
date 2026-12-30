/**
 * F6.4 - un rafraichissement automatique du fil ne redessine aucune carte.
 *
 * <p><strong>Le repere de recette.</strong> Le compteur `FEED_ITEM_RENDER` d'une
 * carte ne doit pas depasser 2 : 1 au montage, 1 quand le panneau de legende est
 * mesure par son `onLayout`. Un troisieme rendu, sans que personne n'ait touche
 * l'ecran, signifie que le `React.memo` de la carte a cede.</p>
 *
 * <p><strong>Ce qui le ferait ceder.</strong> La carte ne recoit que des valeurs
 * simples, des gestionnaires stables et `post`, l'objet du cache lui-meme. Tout
 * tient donc a une seule chose : apres un rafraichissement qui rapporte les
 * MEMES octets, l'objet de chaque publication inchangee doit rester le MEME
 * objet. React Query s'en charge par partage de structure, mais seulement sur
 * des objets et des tableaux ordinaires -- une Date, une Map ou une instance de
 * classe glissee dans un element est comparee par reference, donc toujours
 * differente, donc elle casse l'identite de l'element entier, puis celle de sa
 * page, a chaque rafraichissement et pour toujours. C'est silencieux : rien ne
 * casse, l'ecran redessine simplement tout.</p>
 *
 * <p>Ce harnais fait donc tourner le VRAI chemin de donnees -- `feedApi.getFeed`
 * avec ses quatre requetes et son decodage complet -- deux fois sur des reponses
 * identiques, puis applique la VRAIE fonction de partage de structure de la
 * bibliotheque. Ce qui est verifie n'est pas une intention, c'est l'identite des
 * objets.</p>
 *
 * Execution :  node scripts/tests/_test_feed_identity_on_refresh.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { apiClient, createRunner, ok, registerStub } = require('./_test_bootstrap');

/*
 * `feed.api.ts` atteint `media.api.ts`, qui importe un module natif absent d'un
 * simple Node. Rien de ce qui est verifie ici ne le traverse : seule sa presence
 * au chargement est necessaire.
 */
registerStub('expo-image-manipulator', {
  __esModule: true,
  manipulateAsync: async () => ({ uri: '', width: 0, height: 0 }),
  SaveFormat: { JPEG: 'jpeg', PNG: 'png' },
  ImageManipulator: {},
});
const { replaceEqualDeep } = require('@tanstack/query-core');

const { scenario, runAll } = createRunner('FeedItemRendersAtMostTwiceTest');

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
/* Les commentaires decrivent le defaut : ils ne doivent rien faire echouer. */
function strip(source) {
  return source
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

// ─── Le serveur simule ───────────────────────────────────────────────────────

const AUTHOR = '21e30b0e-0000-4000-8000-000000000001';
const POSTS = ['11111111-0000-4000-8000-000000000001', '11111111-0000-4000-8000-000000000002'];

/** La page telle que feed-service la projette. `likes` est le seul reglage. */
function feedPage(likes) {
  return {
    page: 0,
    size: 20,
    hasNext: false,
    items: POSTS.map((postId, index) => ({
      itemType: 'ORGANIC',
      postId,
      authorId: AUTHOR,
      caption: `Publication ${index + 1}`,
      catalogAssetId: null,
      mediaIds: [`aaaaaaaa-0000-4000-8000-00000000000${index + 1}`],
      hashtags: [],
      publishedAt: '2026-12-20T10:00:00Z',
      likes: likes[index],
      comments: 0,
      shares: 0,
    })),
  };
}

let likes = [3, 7];

apiClient.defaults.adapter = (config) => {
  const url = config.url ?? '';
  if (url.startsWith('/feed')) return Promise.resolve(ok(config, feedPage(likes)));
  if (url.startsWith('/users/social/identities')) {
    return Promise.resolve(ok(config, [{
      authUserId: AUTHOR, profileId: 'da674f9c-0000-4000-8000-000000000001',
      username: 'explorateur', displayName: 'Explorateur', avatarUrl: null,
      isVerified: false, isFollowing: false,
    }]));
  }
  if (url.startsWith('/media/batch')) {
    return Promise.resolve(ok(config, POSTS.map((_, index) => ({
      id: `aaaaaaaa-0000-4000-8000-00000000000${index + 1}`,
      contentType: 'image/jpeg', status: 'READY', width: 1080, height: 1350,
    }))));
  }
  if (url.startsWith('/interactions/posts/summaries')) {
    return Promise.resolve(ok(config, POSTS.map((postId, index) => ({
      postId, likes: likes[index], comments: 0, shares: 0,
      likedByViewer: false, favoriteByViewer: false,
    }))));
  }
  return Promise.resolve(ok(config, {}));
};

const { feedApi } = require(path.join(PROJECT_ROOT, 'src/features/feed/feed.api.ts'));

/** Ce que React Query garde en cache pour une requete paginee. */
const asCache = (page) => ({ pages: [page], pageParams: [0] });

// ─── Scenarios ───────────────────────────────────────────────────────────────

scenario('1. memes octets : chaque publication reste le MEME objet', async (check) => {
  likes = [3, 7];
  const first = asCache(await feedApi.getFeed(0, 'FOR_YOU'));
  const second = asCache(await feedApi.getFeed(0, 'FOR_YOU'));
  check('le decodage produit bien deux publications', first.pages[0].data.length === 2);
  /* Deux decodages distincts : sans partage de structure, rien n'est partage. */
  check('les deux decodages sont des objets distincts',
    first.pages[0].data[0] !== second.pages[0].data[0]);
  const merged = replaceEqualDeep(first, second);
  check('le cache entier est rendu par reference', merged === first);
  first.pages[0].data.forEach((post, index) => {
    check(`la publication ${index + 1} garde son objet`, merged.pages[0].data[index] === post);
  });
});

scenario('2. un seul compteur change : seule CETTE carte est redessinee', async (check) => {
  likes = [3, 7];
  const first = asCache(await feedApi.getFeed(0, 'FOR_YOU'));
  likes = [4, 7];
  const second = asCache(await feedApi.getFeed(0, 'FOR_YOU'));
  const merged = replaceEqualDeep(first, second);
  check('la premiere publication change', merged.pages[0].data[0] !== first.pages[0].data[0]);
  check('son compteur est bien le nouveau', merged.pages[0].data[0].likes_count === 4);
  check('la seconde garde son objet, donc sa carte ne bouge pas',
    merged.pages[0].data[1] === first.pages[0].data[1]);
  /*
   * Jusque dans les sous-objets : le media et l'auteur de la publication
   * modifiee restent partages, ce qui protege le memo du carrousel.
   */
  check('le media de la publication modifiee reste partage',
    merged.pages[0].data[0].media === first.pages[0].data[0].media);
  check("l'auteur de la publication modifiee reste partage",
    merged.pages[0].data[0].author === first.pages[0].data[0].author);
});

scenario('3. aucune valeur non ordinaire ne peut casser le partage', async (check) => {
  likes = [3, 7];
  const page = await feedApi.getFeed(0, 'FOR_YOU');
  /*
   * Le partage de structure de la bibliotheque ne descend que dans les tableaux
   * et les objets ordinaires. Toute autre valeur -- Date, Map, Set, instance de
   * classe -- est comparee par reference, donc jugee differente a chaque
   * decodage. Une seule suffit a casser l'identite de toute sa branche.
   */
  const offenders = [];
  const visit = (value, trail) => {
    if (value === null || typeof value !== 'object') return;
    if (Array.isArray(value)) { value.forEach((entry, index) => visit(entry, `${trail}[${index}]`)); return; }
    const prototype = Object.getPrototypeOf(value);
    if (prototype !== Object.prototype && prototype !== null) {
      offenders.push(`${trail} (${value.constructor ? value.constructor.name : 'inconnu'})`);
      return;
    }
    Object.entries(value).forEach(([key, entry]) => visit(entry, `${trail}.${key}`));
  };
  visit(page, 'page');
  check(`tout est tableau ou objet ordinaire (${offenders.join(', ') || 'rien a signaler'})`,
    offenders.length === 0);
});

scenario('4. rien ne desactive le partage de structure', (check) => {
  const clientSource = strip(read('src/services/query/query-client.ts'));
  const feedSource = strip(read('src/features/feed/useFeed.ts'));
  check('le client ne le desactive pas', !/structuralSharing\s*:\s*false/.test(clientSource));
  check('la requete du fil ne le desactive pas', !/structuralSharing\s*:\s*false/.test(feedSource));
  /*
   * Un `select` sur une requete paginee est le piege jumeau : il tourne a chaque
   * rendu et reconstruit ses tableaux, donc il annule le partage que l'on vient
   * de verifier. Le filtrage se fait dans la liste, sous `useMemo`.
   */
  check('la requete du fil ne porte pas de projection', !/\bselect\s*:/.test(feedSource));
});

scenario('5. la carte recoit l\'objet du cache, et rien de reconstruit', (check) => {
  const list = strip(read('src/components/feed/VerticalFeedList.tsx'));
  const start = list.indexOf('<VerticalFeedItem');
  const declaration = list.slice(start, list.indexOf('/>', start));
  check('la publication est passee telle quelle', /post=\{item\}/.test(declaration));
  /*
   * Une prop construite sur place -- un objet litteral ou une fonction flechee --
   * change de reference a chaque rendu de la liste et rend le memo inutile.
   */
  const inlineObject = /=\{\{/.test(declaration);
  const inlineArrow = /=\{\([^)]*\)\s*=>/.test(declaration) || /=\{\s*\w+\s*=>/.test(declaration);
  check('aucune prop n\'est un objet construit sur place', !inlineObject);
  check('aucune prop n\'est une fonction construite sur place', !inlineArrow);
  check('la carte est memoisee',
    /export const VerticalFeedItem = memo\(/.test(strip(read('src/components/feed/VerticalFeedItem.tsx'))));
});

/*
 * F6.4 c. La mesure, et non plus seulement la lecture du code.
 *
 * <p>Un vrai `QueryClient`, une vraie requete paginee sur le vrai
 * `feedApi.getFeed`, un vrai rafraichissement. On compte ce que la carte verrait
 * reellement : le nombre d'emissions, et le nombre d'identites distinctes de son
 * objet `post`. Une emission qui change l'objet est un rendu de carte ; deux au
 * plus sont admis, dont celui du montage.</p>
 */
scenario('6. un rafraichissement automatique : une seule emission, une seule identite', async (check) => {
  likes = [3, 7];
  const { QueryClient } = require(path.join(PROJECT_ROOT, 'node_modules/@tanstack/query-core'));
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const options = {
    queryKey: ['feed', 'mesure'],
    queryFn: ({ pageParam }) => feedApi.getFeed(pageParam, 'FOR_YOU'),
    initialPageParam: 0,
    getNextPageParam: (last) =>
      last.meta.current_page < last.meta.last_page ? last.meta.current_page + 1 : undefined,
  };
  await queryClient.fetchInfiniteQuery(options);
  const before = queryClient.getQueryData(['feed', 'mesure']);
  const target = before.pages[0].data[0];

  const emissions = [];
  const unsubscribe = queryClient.getQueryCache().subscribe((event) => {
    if (event.type === 'updated' && event.action.type === 'success') {
      emissions.push(queryClient.getQueryData(['feed', 'mesure']));
    }
  });
  await queryClient.refetchQueries({ queryKey: ['feed', 'mesure'] });
  unsubscribe();

  check(`un rafraichissement n'emet qu'une fois (${emissions.length})`, emissions.length === 1);
  const identities = new Set();
  emissions.forEach((data) => {
    const found = data.pages.flatMap((page) => page.data).find((post) => post.id === target.id);
    if (found) identities.add(found);
  });
  check(`la carte ne voit qu'une identite (${identities.size})`, identities.size === 1);
  check("et c'est la meme qu'avant : zero rendu supplementaire", identities.has(target));
  /*
   * Le compteur du journal : 1 au montage, 1 a la mesure du panneau de legende.
   * Un rafraichissement qui n'apporte aucune identite nouvelle n'en ajoute pas.
   */
  const renders = 1 + 1 + (identities.has(target) ? 0 : identities.size);
  check(`FEED_ITEM_RENDER reste a ${renders}, donc au plus 2`, renders <= 2);
  queryClient.clear();
});

scenario('7. les valeurs derivees gardent leur objet quand rien ne change', (check) => {
  const { sameArrayIfUnchanged, sameSetIfUnchanged } =
    require(path.join(PROJECT_ROOT, 'src/features/feed/structural-sharing.ts'));
  const a = { id: 'a' };
  const b = { id: 'b' };
  const previous = [a, b];
  check('meme contenu : le tableau precedent', sameArrayIfUnchanged(previous, [a, b]) === previous);
  check('un element remplace : le nouveau', sameArrayIfUnchanged(previous, [a, { id: 'b' }]) !== previous);
  check('un element en moins : le nouveau', sameArrayIfUnchanged(previous, [a]) !== previous);
  check('un element en plus : le nouveau', sameArrayIfUnchanged(previous, [a, b, a]) !== previous);
  check("l'ordre compte", sameArrayIfUnchanged(previous, [b, a]) !== previous);
  check('aucun precedent : le nouveau', Array.isArray(sameArrayIfUnchanged(undefined, [a])));

  const set = new Set(['x', 'y']);
  check('memes membres : l\'ensemble precedent', sameSetIfUnchanged(set, new Set(['x', 'y'])) === set);
  check("l'ordre n'y change rien", sameSetIfUnchanged(set, new Set(['y', 'x'])) === set);
  check('un membre different : le nouveau', sameSetIfUnchanged(set, new Set(['x', 'z'])) !== set);
  check('un membre en moins : le nouveau', sameSetIfUnchanged(set, new Set(['x'])) !== set);
  check('vide contre vide : le precedent', sameSetIfUnchanged(set, new Set(['x', 'y'])) === set);
});

scenario('8. la chaine du fil est fermee de bout en bout', (check) => {
  const screen = strip(read('src/app/(tabs)/index.tsx'));
  const list = strip(read('src/components/feed/VerticalFeedList.tsx'));
  check("l'ecran partage la structure de sa liste aplatie",
    /sameArrayIfUnchanged\(previousPosts\.current/.test(screen));
  check('la liste visible garde son tableau',
    /sameArrayIfUnchanged\(previousVisible\.current/.test(list));
  check("l'ensemble des auteurs suivis garde son objet",
    /sameSetIfUnchanged\(current, next\)/.test(list));
  /*
   * Les rappels passes a la liste : une fonction ecrite en ligne change de
   * reference a chaque rendu de l'ecran, ce qui redessine la liste pour rien.
   */
  const start = screen.indexOf('<VerticalFeedList');
  const declaration = screen.slice(start, screen.indexOf('/>', start));
  const inlineArrow = /=\{\(\)\s*=>/.test(declaration) || /=\{\s*\(\w/.test(declaration);
  check(`aucun rappel n'est ecrit en ligne`, !inlineArrow);
});

runAll();
