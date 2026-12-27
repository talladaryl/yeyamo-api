/**
 * AP 2.6 — La lenteur du fil : ce que l'avertissement dit vraiment, et le seul
 * redessin de masse qui restait.
 *
 * <p><strong>Ce que le journal du 26/12 contient.</strong></p>
 * <pre>
 *  INFO  FEED_ITEM_RENDER {"postId":"cea57893-…"}            ← UNE seule carte
 *  LOG   VirtualizedList: You have a large list that is slow to update …
 *        {"contentLength": 12780, "dt": 3711.22, "prevDt": 3343.98}
 * </pre>
 *
 * <p><strong>Le `dt` n'est pas une duree de rendu.</strong> Il vient de
 * `VirtualizedList._onScroll`
 * (`node_modules/@react-native/virtualized-lists/Lists/VirtualizedList.js:1755`) :
 * {@code dt = timestamp - this._scrollMetrics.timestamp}, soit l'ecart entre
 * DEUX EVENEMENTS DE DEFILEMENT consecutifs. L'avertissement tombe quand
 * {@code dt > 500 && prevDt > 500 && contentLength > 5 * visibleLength}, et une
 * seule fois par liste ({@code !this._hasWarned.perf}).</p>
 *
 * <p>Le fil YeYamo est pagine plein ecran : on fait defiler d'une page, on
 * regarde la video quelques secondes, on refait defiler. Deux evenements de
 * defilement separes de 3,7 s sont donc le FONCTIONNEMENT NORMAL de cet ecran,
 * pas une image perdue. Avec 16 cartes de ~800 points, `contentLength` (12780)
 * depasse forcement cinq hauteurs d'ecran : la condition est remplie des la
 * premiere pause. L'avertissement est un faux positif pour une liste paginee, et
 * le journal le confirme lui-meme -- une seule ligne `FEED_ITEM_RENDER` au
 * moment ou il tombe, donc une seule carte redessinee, donc le `React.memo`
 * tient.</p>
 *
 * <p><strong>Le defaut reel, lui, etait ailleurs.</strong> La carte appelait
 * `useWindowDimensions()`. `React.memo` ne compare que des PROPS : une valeur qui
 * entre par un hook lui echappe entierement. Chaque carte montee ouvrait donc son
 * abonnement a `Dimensions`, et tout evenement de dimension -- rotation, clavier,
 * insets Android -- redessinait toutes les cartes montees d'un coup, memo ou pas.
 * La largeur est maintenant mesuree une seule fois par la liste, dans le meme
 * `onLayout` que la hauteur, et passee en prop.</p>
 *
 * Exécution :  node scripts/tests/_test_feed_render_cost.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('AP 2.6 — coût de rendu du fil');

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
function code(relative) { return strip(read(relative)); }

// ---------------------------------------------------------------------------
// FeedCardMemoHoldsTest — rien n'entre dans la carte hors des props
// ---------------------------------------------------------------------------

scenario('La carte ne lit plus aucune dimension par un hook', (check) => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  check('plus de useWindowDimensions', !/useWindowDimensions/.test(item));
  check('la largeur arrive en prop', /itemWidth/.test(item));
  check('et elle alimente le carrousel', /width=\{itemWidth\}/.test(item));
  // `useSafeAreaInsets` reste : il ne change qu'a la rotation, et la pastille du
  // haut en depend directement. Ce qui compte est qu'il n'y en ait pas d'autre.
  const hooks = (item.match(/\buse[A-Z][A-Za-z]*\(/g) ?? [])
    .map((name) => name.slice(0, -1))
    .filter((name) => !['useState', 'useRef', 'useMemo', 'useCallback', 'useEffect'].includes(name));
  check(`un seul hook externe dans la carte (${hooks.join(', ') || 'aucun'})`,
    hooks.length === 1 && hooks[0] === 'useSafeAreaInsets');
});

scenario('La liste mesure la largeur une seule fois', (check) => {
  const list = code('src/components/feed/VerticalFeedList.tsx');
  check('un etat pour la largeur', /const \[itemWidth, setItemWidth\] = useState\(0\)/.test(list));
  check('mesuree dans le meme onLayout que la hauteur',
    /onLayout=\{\(event\) => \{[\s\S]{0,260}setItemHeight\([\s\S]{0,160}setItemWidth\(/.test(list));
  check('et passee a la carte', /itemWidth=\{itemWidth\}/.test(list));
  check('elle est dans les dependances de renderItem', /itemHeight, itemWidth,/.test(list));
  check('plus aucun useWindowDimensions dans la liste', !/useWindowDimensions\(/.test(list));
});

scenario('Chaque prop de la carte est comparable par le memo', (check) => {
  const list = read('src/components/feed/VerticalFeedList.tsx');
  const open = list.indexOf('<VerticalFeedItem');
  const block = list.slice(open, list.indexOf('/>;', open));
  check('le bloc de rendu a bien ete trouve', open > 0 && block.length > 100);
  /*
   * Une fonction fleche ECRITE DANS LA JSX est recreee a chaque rendu de la
   * liste : la comparaison superficielle du memo echoue alors pour TOUTES les
   * cartes, a chaque fois. Toutes les actions doivent donc venir d'un
   * `useCallback` nomme.
   */
  const inlineArrows = block.match(/=\{\([^)]*\)\s*=>/g) ?? [];
  check(`aucune fonction fleche en ligne (${inlineArrows.length})`, inlineArrows.length === 0);
  // Chaque gestionnaire est un identifiant simple, donc une valeur stable.
  const handlers = block.match(/\son[A-Z][A-Za-z]*=\{[^}]*\}/g) ?? [];
  check(`les ${handlers.length} gestionnaires sont des identifiants`,
    handlers.length >= 10 && handlers.every((prop) => /=\{handle[A-Za-z]+\}$/.test(prop)));
  // Et le seul objet transmis est la publication elle-meme, plus les refs du
  // guide, que la liste memorise.
  check('la publication est passee telle quelle', /\bpost=\{item\}/.test(block));
  check('les refs du guide sont memorisees',
    /const actionRefs = useMemo\(\(\) => \(\{ like: likeRef, comment: commentRef \}\), \[\]\)/
      .test(read('src/app/(tabs)/index.tsx')));
});

scenario('Le cache du fil ne remplace que la publication qui change', (check) => {
  const useFeed = code('src/features/feed/useFeed.ts');
  // Sans cette garde, un J'aime recree TOUS les objets, et le memo tombe partout.
  check('une page inchangee garde son identite', /if \(!pageChanged\) return page;/.test(useFeed));
  check('un cache inchange garde la sienne', /return cacheChanged \? \{ \.\.\.current, pages \} : current;/.test(useFeed));
  check('et une publication non concernee n\'est pas recopiee',
    /if \(isSponsoredFeedItem\(item\) \|\| !matches\(item\)\) return item;/.test(useFeed));
  // La deduplication filtre, elle ne reconstruit pas : les identites survivent.
  const screen = code('src/app/(tabs)/index.tsx');
  check('la deduplication ne recopie aucun objet',
    /return items\.filter\(\(item\) => \{/.test(screen) && !/items\.map\(/.test(screen));
});

scenario('Le compteur de rendus rend la mesure lisible', (check) => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  check('le compteur existe', /const renderCount = useRef\(0\)/.test(item));
  check('il est incremente a chaque rendu', /renderCount\.current \+= 1/.test(item));
  check('et il part dans la trace', /FEED_ITEM_RENDER', \{ postId, renders: renderCount\.current \}/.test(item));
  check('la trace reste reservee au developpement', /if \(__DEV__\) traceFeedRuntime\('FEED_ITEM_RENDER'/.test(item));
});

// ---------------------------------------------------------------------------
// L'avertissement lui-meme : sa condition, telle que React Native l'ecrit
// ---------------------------------------------------------------------------

scenario('L’avertissement de VirtualizedList mesure un écart de défilement', (check) => {
  const source = fs.readFileSync(
    path.join(PROJECT_ROOT, 'node_modules/@react-native/virtualized-lists/Lists/VirtualizedList.js'),
    'utf8',
  ).replace(/\r\n/g, '\n');
  const at = source.indexOf('slow to update');
  check('l’avertissement est bien là', at > 0);
  const before = source.slice(Math.max(0, at - 900), at);
  check('dt est un écart entre deux horodatages de défilement',
    /const dt = this\._scrollMetrics\.timestamp[\s\S]{0,120}timestamp - this\._scrollMetrics\.timestamp/.test(before));
  check('le seuil est de 500 ms, deux fois de suite', /dt > 500 &&[\s\S]{0,80}_scrollMetrics\.dt > 500/.test(before));
  check('et il faut cinq hauteurs d’écran de contenu',
    /contentLength > 5 \* visibleLength/.test(before));
  check('il ne tombe qu’une fois par liste', /!this\._hasWarned\.perf/.test(before));

  // Le fil est pagine plein ecran : une pause de plus de 500 ms entre deux
  // defilements est son fonctionnement normal, pas une image perdue.
  const list = code('src/components/feed/VerticalFeedList.tsx');
  check('le fil est bien pagine', /pagingEnabled/.test(list) && /snapToInterval=\{itemHeight\}/.test(list));
  check('une carte occupe toute la hauteur', /getItemLayout[\s\S]{0,180}length: itemHeight/.test(list));
});

runAll();
