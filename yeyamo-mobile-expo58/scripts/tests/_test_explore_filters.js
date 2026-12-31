/**
 * T2-B 4.1 et 4.2 — les filtres d'Explorer, et la vraie raison d'une liste vide.
 *
 * <p>Constat de Daryl : le filtre « Événements » ne rend jamais rien, alors que
 * le rail « Événements à venir » du même écran en affiche. Et quand une liste
 * est vide, rien ne dit pourquoi.</p>
 *
 * <p><strong>Cause de 4.1.</strong> Tous les filtres rapides menaient à la
 * recherche, qui interroge l'index de découverte. Or `DiscoveryEventConsumer`
 * ne consomme que `catalog.events`, `content.events` et `interaction.events` :
 * aucun événement de event-service n'entre dans cet index. Le filtre rendait
 * donc toujours « aucun résultat ». Le rail, lui, lit event-service en direct —
 * exactement l'asymétrie mesurée. Deuxième défaut sur la même route :
 * `findVisibleUpcoming` filtrait `startAt > :after`, ce qui faisait disparaître
 * un événement DÈS SON DÉBUT, et ignorait le pays du compte.</p>
 *
 * <p><strong>Cause de 4.2.</strong> Les listes n'avaient qu'un seul message,
 * celui de la liste vide, affiché AUSSI en cas d'échec réseau : une requête en
 * erreur rend `data` indéfini, donc une liste vide. « Aucune expérience
 * publiée » s'affichait là où il fallait lire « ça n'a pas pu être chargé », et
 * sans aucun moyen de réessayer. L'écran des lieux et celui des événements
 * n'avaient, eux, AUCUN état vide.</p>
 *
 * Exécution :  node scripts/tests/_test_explore_filters.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');
const { emploieLaPhrase, pourquoi } = require('./_i18n_phrase');

const { scenario, runAll } = createRunner();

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
const serverCode = (relative) =>
  strip(fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n'));

// ---------------------------------------------------------------------------
// 4.1 — un seul critère, une seule source pour les événements
// ---------------------------------------------------------------------------

scenario('Le critère de visibilité d\'un événement est unique et documenté', (check) => {
  const repository = serverCode('event-service/src/main/java/com/yeyamo_mobile/api/event_service/repository/EventRepository.java');
  check('publié et public', /e\.status = :status and e\.visibility = :visibility/.test(repository));
  check('un événement reste visible tant qu\'il n\'est pas terminé', /e\.endAt >= :now/.test(repository));
  check('il ne disparaît plus dès son début', !/e\.startAt > :after/.test(repository));
  check('le pays du compte filtre, sans masquer un événement sans pays',
    /:countryCode is null or e\.geography\.countryCode is null/.test(repository));
});

scenario('Le pays voyage du compte jusqu\'à la requête', (check) => {
  const controller = serverCode('event-service/src/main/java/com/yeyamo_mobile/api/event_service/controller/EventController.java');
  check('le serveur accepte le pays', /upcoming\(\s*@RequestParam\(required = false\) String countryCode/.test(controller));

  const service = serverCode('event-service/src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java');
  check('le service le transmet', /findUpcoming\(String countryCode\)/.test(service));

  const hook = code('src/features/events/useEvents.ts');
  check('l\'application envoie le pays sélectionné', /selectedCountryCode/.test(hook));
  check('le pays fait partie de la clé de cache', /\['events'[^\]]*countryCode|countryCode\]/.test(hook));
});

scenario('Le filtre « Événements » mène à event-service, nulle part ailleurs', (check) => {
  const explore = code('src/app/(tabs)/explore.tsx');
  check('depuis Explorer', /type === 'EVENT'[\s\S]{0,200}\/\(explore\)\/events/.test(explore));
  check('et plus vers l\'index de découverte', !/params: nearby \? \{ nearby: '1', regionCode \} : type \? \{ type \} : \{\}[\s\S]{0,40}EVENT/.test(explore));

  const search = code('src/app/(explore)/search.tsx');
  check('depuis la recherche aussi', /nextType === 'EVENT' && !nextNearby[\s\S]{0,120}\/\(explore\)\/events/.test(search));
  // T2b : la garantie est que l'ecran DIT la raison et OFFRE le chemin, dans
  // les deux langues ; la tournure francaise vit desormais au dictionnaire.
  check('et si les filtres avancés les demandent, l\'écran le dit',
    emploieLaPhrase(search, 'explore.lists.eventsNotInSearch'),
    pourquoi(search, 'explore.lists.eventsNotInSearch'));
  check('avec le chemin qui aboutit',
    emploieLaPhrase(search, 'explore.lists.seeUpcomingEvents'),
    pourquoi(search, 'explore.lists.seeUpcomingEvents'));
});

// ---------------------------------------------------------------------------
// 4.2 — l'état vide dit la vraie raison
// ---------------------------------------------------------------------------

scenario('Un échec ne se lit plus « il n\'y a rien »', (check) => {
  const component = code('src/components/explore/ListStateMessage.tsx');
  check('les deux raisons sont distinctes', /isError \? errorLabel : emptyLabel/.test(component));
  check('un échec propose de relancer',
    /isError && onRetry[\s\S]{0,260}common\.retry/.test(component) && emploieLaPhrase(component, 'common.retry'),
    pourquoi(component, 'common.retry'));
  check('le chargement ne se lit pas comme un vide', /if \(isLoading\)[\s\S]{0,120}ActivityIndicator/.test(component));
});

scenario('Chaque liste d\'exploration transmet l\'état réel de sa requête', (check) => {
  const screens = [
    ['src/app/(explore)/experiences.tsx', 'query.isError'],
    ['src/app/(explore)/challenges.tsx', 'challenges.isError'],
    ['src/app/(explore)/art-categories.tsx', 'artworks.isError'],
    ['src/app/(explore)/proverbs.tsx', 'query.isError'],
    ['src/features/culture/components/CultureListScreen.tsx', 'contents.isError'],
  ];
  screens.forEach(([file, expression]) => {
    const source = code(file);
    check(`${path.basename(file)} : l'échec est distingué`, source.includes(`isError={`) && source.includes(expression));
  });
  const catalog = code('src/features/culture/components/CatalogListScreen.tsx');
  /*
   * T2b : le repli d'`errorLabel` ne peut plus etre un parametre par defaut --
   * `t` n'existe pas encore a cet endroit -- donc il est resolu dans le corps.
   * Ce que la regle garantit reste le meme : la liste partagee RECOIT l'etat de
   * son appelant, et porte un repli quand il n'en passe pas.
   */
  check('la liste partagée reçoit l\'état de son appelant',
    /isError=false,onRetry,errorLabel\}/.test(catalog)
    && /errorText\s*=\s*errorLabel\s*\?\?\s*t\(/.test(catalog));
});

scenario('L\'écran des lieux nomme la catégorie demandée', (check) => {
  const places = code('src/app/(explore)/places.tsx');
  check('un état vide existe enfin', /ListEmptyComponent=/.test(places));
  check('la catégorie est nommée',
    emploieLaPhrase(places, 'explore.lists.noPublishedCategory')
    && /\{ category: categoryLabel\.toLowerCase\(\) \}/.test(places),
    pourquoi(places, 'explore.lists.noPublishedCategory'));
  check('le libellé vient du référentiel du serveur', /useCategories\(\)/.test(places));
  check('un échec se distingue', /allPlacesQuery\.isError \|\| nearbyPlacesQuery\.isError/.test(places));
  check('et propose de relancer', /allPlacesQuery\.refetch\(\)/.test(places));
  check('la localisation refusée a sa propre raison',
    emploieLaPhrase(places, 'explore.lists.placesLocationHint'),
    pourquoi(places, 'explore.lists.placesLocationHint'));
});

scenario('L\'écran des événements n\'est plus blanc', (check) => {
  const events = code('src/app/(explore)/events.tsx');
  check('un état vide existe enfin', /ListEmptyComponent=/.test(events));
  check('la vraie raison est nommée',
    emploieLaPhrase(events, 'explore.lists.noEvent'), pourquoi(events, 'explore.lists.noEvent'));
  check('un échec se distingue', /eventsQuery\.isError/.test(events));
  check('et propose de relancer', /eventsQuery\.refetch\(\)/.test(events));
});

scenario('Aucune donnée de maquette dans un parcours réel', (check) => {
  const artisans = code('src/app/(explore)/artisans.tsx');
  check('les visuels de démonstration ne décorent plus les disciplines réelles',
    !/demoArtCategories\.find/.test(artisans));
  check('le catalogue de démonstration n\'est plus importé ici',
    !/import \{ demoArtCategories \}/.test(artisans));
  check('la carte ne montre que ce que le serveur renvoie',
    /title=\{item\.name\} subtitle=\{item\.description/.test(artisans));

  // Partout ailleurs, la lecture d'un catalogue de démonstration reste derrière
  // le mode démo. On le vérifie pour chaque écran qui en importe un.
  [
    'src/app/(explore)/art-categories.tsx',
    'src/app/(explore)/proverbs.tsx',
    'src/app/(explore)/proverbs/category/[slug].tsx',
    'src/app/(explore)/languages.tsx',
    'src/app/(explore)/recipes/country/[code].tsx',
  ].forEach((file) => {
    const source = code(file);
    check(`${path.basename(file)} : le mode démo est détecté avant toute lecture de maquette`,
      /sessionMode\?\.startsWith\('demo-'\)/.test(source));
  });
});

runAll();
