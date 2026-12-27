/**
 * H2 2.1 et 2.3 - Le fil : cadrage des médias, et le bouton d'une activité.
 *
 * <p><strong>2.1.</strong> Le fil reste un pager plein écran — décision de Daryl,
 * déjà appliquée en T2-D — mais l'image à l'intérieur de la page était en
 * `cover` : agrandie jusqu'à REMPLIR la page, puis rognée. Sur 1080×2400, une
 * photo 4:5 était portée à 1920 points de large pour 1080 disponibles, soit 44 %
 * coupés et un sujet grossi 1,8 fois ; un paysage 16:9 perdait 75 % de sa
 * largeur. D'où l'impression, juste, que « certaines » images étaient zoomées —
 * celles qui ne sont pas déjà au format vertical du téléphone.</p>
 *
 * <p><strong>2.3.</strong> Une sortie mène à son groupe, un événement à sa page.
 * Le fil portait « Accéder au groupe » pour les deux.</p>
 *
 * Execution :  node scripts/tests/_test_feed_activity_button.js
 */

'use strict';

require('sucrase/register/ts');
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const { createRunner } = require('./_test_bootstrap');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');

const code = (relative) =>
  fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')
    .replace(/\r\n/g, '\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1'))
    .join('\n');

const serverCode = (relative) =>
  fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');

const { feedActionLabel } = require(PROJECT_ROOT + '/src/features/events/activity-action.ts');

const { scenario, runAll } = createRunner('H2 2.1 / 2.3 — le fil');

// ---- 2.1 : le média est montré en entier, dans une page plein écran -------

scenario('Le fil montre le média en entier, sans le rogner', () => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  assert.ok(item.includes('contentFit="contain"'), 'le carrousel du fil doit être en contain');
  // Et la page, elle, garde toute la hauteur de l'écran : c'est la différence
  // avec la phase 3.3 de T2-D, que Daryl a fait annuler.
  assert.ok(item.includes('style={{ height: itemHeight }}'), 'la page reste plein écran');
  assert.ok(item.includes("height={itemHeight}"), 'le carrousel occupe toute la page');
});

scenario('L’encart sponsorisé suit le même cadrage que le fil', () => {
  const card = code('src/components/feed/SponsoredFeedCard.tsx');
  const covers = card.match(/contentFit="cover"/g) ?? [];
  assert.equal(covers.length, 0, 'deux cadrages dans un seul défilement seraient incohérents');
  const contains = card.match(/contentFit="contain"/g) ?? [];
  assert.equal(contains.length, 3, 'la vidéo, son affiche et l’image fixe');
});

scenario('L’affiche d’une vidéo ne saute pas d’un cadrage à l’autre', () => {
  const carousel = code('src/components/media/MediaCarousel.tsx');
  // L'affiche et la miniature de chargement suivaient `cover` en dur : une vidéo
  // paysage s'affichait zoomée tant qu'elle ne jouait pas, puis sautait.
  const page = carousel.slice(carousel.indexOf('function CarouselVideoPage'));
  assert.ok(!page.includes('contentFit="cover"'),
    'rien dans la page vidéo ne doit figer le cadrage');
  assert.ok(page.includes('contentFit={contentFit}'));
});

scenario('Le fond des bandes est plat, sans dégradé ni flou', () => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  assert.ok(item.includes("className=\"bg-[#0A0A0A]\""), 'fond uni');
  // La règle de design interdit les dégradés : le seul LinearGradient autorisé
  // dans le fil est le voile de lisibilité sous la légende, pas derrière le média.
  const carousel = code('src/components/media/MediaCarousel.tsx');
  assert.ok(!carousel.includes('LinearGradient'), 'aucun dégradé derrière le média');
  assert.ok(!/blurRadius|BlurView/.test(carousel), 'aucun flou derrière le média');
});

// ---- 2.3 : le bouton d'une activité --------------------------------------

scenario('La règle de libellé existe et tranche dans les deux sens', () => {
  assert.equal(feedActionLabel('OUTING'), 'Accéder au groupe');
  assert.equal(feedActionLabel('EVENT'), "Voir l'événement");
});

scenario('Le fil lit le sous-type, et ne décide plus sur le seul type', () => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  /*
   * MISE A JOUR 3b (D3). La règle a été INVERSÉE, et c'est une décision de
   * Daryl : en phase 2 un sous-type nul valait « sortie » ; la production a
   * montré « Accéder au groupe » sur un ÉVÉNEMENT, dont la projection du fil
   * porte NULL. Désormais seul un `OUTING` explicite mène au groupe.
   */
  assert.ok(item.includes('activityActionFor(post.reference_subtype,'),
    'la décision vient de la règle partagée, et plus d’un ternaire local');
  assert.ok(item.includes('const isOuting = isActivity'));
  /*
   * MISE A JOUR AP 2.3. `isPartnerEvent` est devenu `opensActivityPage` : la
   * branche ne porte plus seulement un événement de partenaire, mais TOUT ce qui
   * mène à une page — un événement, et une sortie qu'on n'a pas rejointe. Le nom
   * d'avant aurait menti sur ce que la branche contient.
   */
  assert.ok(item.includes('const opensActivityPage = isActivity'));
  assert.ok(!item.includes('isPartnerEvent'), 'plus aucun reste de l’ancien nom');
  // Plus aucun libellé en dur : le fil passe par la règle partagée.
  assert.ok(!item.includes("label=\"Accéder au groupe\""), 'plus de libellé figé');
  assert.ok((item.match(/label=\{activityAction\.label\}/g) ?? []).length === 2,
    'les deux boutons lisent le même libellé résolu');
});

scenario('Un événement mène à sa page, jamais à un groupe', () => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  const eventButton = item.slice(item.indexOf('{opensActivityPage ?'));
  const block = eventButton.slice(0, eventButton.indexOf('/> : null}'));
  assert.ok(block.includes('openDetail(`/(events)/${post.reference_id}`'),
    'un événement n’a pas de groupe en V1 (décision T2-C)');
  assert.ok(!block.includes('onOpenOutingGroup'));
});

scenario('Le lien n’est jamais affiché deux fois', () => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  // La carte « Associé à » porte déjà « Voir l'événement » : elle doit être
  // exclue pour TOUTE activité, et non pour les seules sorties.
  assert.ok(item.includes('const showReferenceCard = !isActivity && !hasLinkedChip;'));
  // Et le panneau doit s'ouvrir pour un événement sans description ni lieu,
  // sinon le bouton n'aurait nulle part où s'afficher.
  assert.ok(item.includes('post.place_tag || isActivity'));
});

scenario('Le bouton est le dernier élément, au-dessus de la barre de navigation', () => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  const panel = item.slice(item.indexOf('{hasInformationPanel ?'));
  // Les deux boutons d'activité ferment le panneau : rien ne vient après eux,
  // donc ils sont les plus bas, et ils sont frères de la légende dans une
  // colonne — ils ne peuvent pas la chevaucher.
  const lastButton = Math.max(panel.indexOf('{isOuting ?'), panel.indexOf('{isPartnerEvent ?'));
  assert.ok(lastButton > panel.indexOf('{description ?'), 'le bouton vient après la légende');
  assert.ok(lastButton > panel.indexOf('showReferenceCard ?'), 'et après la carte d’association');

  // La marge de sécurité des deux plateformes est déjà dans l'inset.
  const metrics = code('src/components/navigation/tabBarMetrics.ts');
  assert.ok(metrics.includes('obstruction: bottom + TAB_BAR_HEIGHT + TAB_BAR_CONTENT_GAP'));
  assert.ok(metrics.includes('insets.bottom'), 'safe-area Android et iOS comprise');
  const list = code('src/components/feed/VerticalFeedList.tsx');
  // Le 18 figé est devenu `FEED_OVERLAY_GAP`, nommé pour que le réglage visuel
  // de l'écart (H2 3.x) tienne en un seul endroit. La règle ne change pas :
  // l'inset part de l'obstruction de la barre, donc de sa marge de sécurité.
  assert.ok(list.includes('const bottomOverlayInset = tabBar.obstruction + FEED_OVERLAY_GAP;'));
});

// ---- la chaîne serveur du sous-type ---------------------------------------

scenario('Le sous-type traverse toute la chaîne serveur', () => {
  const outbox = serverCode(
    'content-service/src/main/java/com/yeyamo_mobile/api/content_service/infrastructure/outbox/JpaContentOutboxAdapter.java');
  assert.ok(outbox.includes('payload.put("referenceSubtype",post.getReferenceSubtype())'),
    'content-service posait le champ sans jamais l’émettre');

  const consumer = serverCode(
    'feed-service/src/main/java/com/yeyamo_mobile/api/feed_service/infrastructure/messaging/FeedEventConsumer.java');
  assert.ok(consumer.includes('text(payload, "referenceSubtype", null)'));

  const feedItem = serverCode(
    'feed-service/src/main/java/com/yeyamo_mobile/api/feed_service/application/FeedItem.java');
  assert.ok(feedItem.includes(',String referenceSubtype'), 'FeedItem n’avait pas le champ du tout');

  const migration = serverCode(
    'feed-service/src/main/resources/db/migration/V14__feed_reference_subtype.sql');
  assert.ok(migration.includes('ADD COLUMN IF NOT EXISTS'), 'idempotente');
  // Les COMMENTAIRES d'abord : celui de cette migration cite « DELETE ni
  // TRUNCATE » pour dire qu'elle n'en contient pas, et le mot se faisait prendre
  // pour l'instruction. Ce sont les instructions qu'on vérifie, pas la prose.
  const statements = migration.split('\n').filter((line) => !line.trim().startsWith('--')).join('\n');
  assert.ok(!/\bDELETE\b|\bTRUNCATE\b/.test(statements), 'elle ne supprime rien');
  assert.ok(!statements.includes('TIMESTAMPTZ'), 'convention du dépôt');
  assert.ok(!/CREATE INDEX[\s\S]*WHERE/.test(statements), 'aucun index partiel');
});

// ---- le reglage visuel demande par Daryl ---------------------------------

scenario('Le texte du fil est pose pres de la barre de navigation', () => {
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  const list = code('src/components/feed/VerticalFeedList.tsx');

  /*
   * L'ecart visible = TAB_BAR_CONTENT_GAP + FEED_OVERLAY_GAP + PANEL_BOTTOM_OFFSET.
   * Il valait 8 + 18 + 8 = 34 points -- le nom de l'auteur et la legende
   * flottaient trop haut. Il vaut 8 + 0 + 4 = 12.
   */
  const metrics = code('src/components/navigation/tabBarMetrics.ts');
  const contentGap = Number(/TAB_BAR_CONTENT_GAP = (\d+)/.exec(metrics)[1]);
  const overlayGap = Number(/FEED_OVERLAY_GAP = (\d+)/.exec(list)[1]);
  const panelOffset = Number(/PANEL_BOTTOM_OFFSET = (\d+)/.exec(item)[1]);

  assert.equal(contentGap + overlayGap + panelOffset, 12,
    'l’écart entre le texte et le bord haut de la barre');
  // Et il reste strictement positif : collé n'est pas superposé.
  assert.ok(panelOffset > 0, 'le panneau ne doit pas toucher la barre');

  // Le panneau ET les points du carrousel lisent la MÊME constante : ils ne
  // peuvent pas diverger quand on règle la valeur.
  assert.ok(item.includes('bottom: bottomOverlayInset + PANEL_BOTTOM_OFFSET'));
  assert.ok(item.includes('indicatorBottomInset={bottomOverlayInset + PANEL_BOTTOM_OFFSET'));
});

scenario('La marge de sécurité reste comptée sous la barre', () => {
  // C'est ce qui rend le réglage sûr : baisser l'écart ne fait jamais passer le
  // texte sous le menu système, puisque l'inset n'est pas dans cet écart.
  const metrics = code('src/components/navigation/tabBarMetrics.ts');
  assert.ok(metrics.includes('insets.bottom'));
  assert.ok(metrics.includes('obstruction: bottom + TAB_BAR_HEIGHT + TAB_BAR_CONTENT_GAP'));
  const list = code('src/components/feed/VerticalFeedList.tsx');
  assert.ok(list.includes('tabBar.obstruction + FEED_OVERLAY_GAP'));
});

runAll();
