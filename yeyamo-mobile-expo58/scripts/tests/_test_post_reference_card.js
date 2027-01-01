/**
 * C6c L3 — la carte « Associé à » d'une publication.
 *
 * <p>Ce que ce harnais fixe, type par type : l'icône Feather, le libellé du
 * type, la phrase d'action (« Voir la recette », « Voir le lieu »…) et la
 * destination, qui doit être un écran de détail qui EXISTE. Plus les deux cas
 * limites : aucune association, donc aucune carte ; et un élément qu'on ne sait
 * pas ouvrir, donc une carte sans action qui dit « Contenu indisponible ».</p>
 *
 * <p>Tourne contre le VRAI `features/post/post-reference.ts` et le VRAI
 * `utils/resource-route.ts`, l'unique liste blanche de routes du produit.</p>
 *
 * Execution :  node scripts/tests/_test_post_reference_card.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const { postReferenceCard, ASSOCIABLE_KINDS } =
  require(PROJECT_ROOT + '/src/features/post/post-reference.ts');

const { scenario, runAll } = createRunner();

scenario('Chaque type a son icône, son libellé et son écran', (check) => {
  const place = postReferenceCard({ referenceType: 'PLACE', referenceId: 'p-1', referenceTitle: 'Chutes de la Lobé' });
  check('lieu : titre', place.title === 'Chutes de la Lobé', String(place.title));
  check('lieu : action', place.action === 'Voir le lieu', place.action);
  check('lieu : route', place.href === '/(places)/p-1', String(place.href));
  check('lieu : icône', place.icon === 'map-pin', place.icon);

  const event = postReferenceCard({ referenceType: 'EVENT', referenceId: 'e-1', referenceTitle: 'Soirée Makossa' });
  check('événement : action', event.action === 'Voir l’événement', event.action);
  check('événement : route', event.href === '/(events)/e-1', String(event.href));

  const artwork = postReferenceCard({ referenceType: 'ARTWORK', referenceId: 'a-1' });
  check('œuvre : route', artwork.href === '/(explore)/artworks/a-1', String(artwork.href));

  const artisan = postReferenceCard({ referenceType: 'ARTISAN', referenceId: 'ar-1' });
  check('artisan : route', artisan.href === '/(explore)/artisans/ar-1', String(artisan.href));

  const challenge = postReferenceCard({ referenceType: 'CULTURE_CHALLENGE', referenceId: 'c-1' });
  check('défi : route', challenge.href === '/(explore)/challenges/c-1', String(challenge.href));

  const lesson = postReferenceCard({ referenceType: 'LANGUAGE_LESSON', referenceId: 'l-1' });
  check('leçon : route', lesson.href === '/(explore)/language-lessons/l-1', String(lesson.href));
  check('leçon : action', lesson.action === 'Voir la leçon', lesson.action);
});

scenario('Une cible culturelle précise le contenu : proverbe ou recette', (check) => {
  const recipe = postReferenceCard({
    referenceType: 'CULTURE_CONTENT', referenceId: 'r-1', targetType: 'RECIPE', referenceTitle: 'Ndolé',
  });
  check('recette : action', recipe.action === 'Voir la recette', recipe.action);
  check('recette : route dédiée', recipe.href === '/(explore)/recipes/r-1', String(recipe.href));
  check('recette : libellé du type', recipe.typeLabel === 'Recette', recipe.typeLabel);

  const proverb = postReferenceCard({
    referenceType: 'CULTURE_CONTENT', referenceId: 'pr-1', targetType: 'PROVERB',
  });
  check('proverbe : action', proverb.action === 'Voir le proverbe', proverb.action);
  check('proverbe : route dédiée', proverb.href === '/(explore)/proverbs/pr-1', String(proverb.href));

  // Sans cible : le contenu culturel generique a son propre ecran.
  const content = postReferenceCard({ referenceType: 'CULTURE_CONTENT', referenceId: 'cc-1' });
  check('contenu culturel : route', content.href === '/(explore)/culture/cc-1', String(content.href));
  check('contenu culturel : action', content.action === 'Voir le contenu', content.action);
});

scenario('Sans association, aucune carte', (check) => {
  check('type absent', postReferenceCard({}) === null);
  check('NONE', postReferenceCard({ referenceType: 'NONE', referenceId: null }) === null);
  check('chaîne vide', postReferenceCard({ referenceType: '   ' }) === null);
  // Un type que le produit ne sait pas ouvrir n'invente pas d'ecran.
  check('type inconnu', postReferenceCard({ referenceType: 'BANANE', referenceId: 'x' }) === null);
});

scenario('Élément introuvable : carte sans action, « Contenu indisponible »', (check) => {
  const orphan = postReferenceCard({ referenceType: 'PLACE', referenceId: null, referenceTitle: 'Un lieu' });
  check('la carte existe quand même', orphan !== null);
  check('sans destination', orphan.href === null, String(orphan.href));
  check('marquée indisponible', orphan.unavailable === true);
  check('et le dit', orphan.unavailableLabel === 'Contenu indisponible', orphan.unavailableLabel);
  check('identifiant vide : même résultat',
    postReferenceCard({ referenceType: 'EVENT', referenceId: '   ' }).unavailable === true);
});

scenario('Sans titre figé, le libellé du type suffit', (check) => {
  // Les cartes du fil n'ont pas `referenceTitle` : feed-service sert sa propre
  // projection. L3 prevoit exactement ce repli.
  const noTitle = postReferenceCard({ referenceType: 'PLACE', referenceId: 'p-1' });
  check('aucun titre', noTitle.title === null, String(noTitle.title));
  check('mais un libellé de type', noTitle.typeLabel === 'Lieu', noTitle.typeLabel);
  check('et une destination', noTitle.href === '/(places)/p-1', String(noTitle.href));
  check('un titre blanc compte comme absent',
    postReferenceCard({ referenceType: 'PLACE', referenceId: 'p-1', referenceTitle: '   ' }).title === null);
});

scenario('Chaque type proposé à la création a un écran de détail', (check) => {
  // L1 : « Aucun type sans ecran de detail ». La liste proposee et la liste
  // affichable viennent du MEME fichier, donc elles ne peuvent pas diverger.
  for (const entry of ASSOCIABLE_KINDS) {
    const card = entry.key === 'PROVERB' || entry.key === 'RECIPE'
      ? postReferenceCard({ referenceType: 'CULTURE_CONTENT', referenceId: 'x-1', targetType: entry.key })
      : postReferenceCard({ referenceType: entry.key, referenceId: 'x-1' });
    const english = require('../../src/i18n/locales/en.json').reference[entry.route];
    check(`${entry.key} possède un libellé anglais`, Boolean(english?.type && english?.action));
    check(`${entry.key} ouvre un écran`, Boolean(card && card.href), `${entry.key} -> ${card && card.href}`);
  }
  check('huit types proposés', ASSOCIABLE_KINDS.length === 8, String(ASSOCIABLE_KINDS.length));
});

scenario('C6 0.3 — la carte du fil reçoit le titre projeté par feed-service', (check) => {
  // Le titre n'arrivait pas aux cartes du fil : `PostReferenceCard` lisait bien
  // `post.reference_title`, mais `mapFeedItem` ne le remplissait que sur la page
  // de détail, servie par content-service. Le fil, servi par feed-service,
  // laissait le champ absent — d'où « Lieu » sans nom.
  const source = require('fs').readFileSync(PROJECT_ROOT + '/src/features/feed/feed.api.ts', 'utf8');
  check('l\'élément du fil déclare referenceTitle',
    /interface BackendFeedItem[\s\S]*?referenceTitle\?: string \| null;[\s\S]*?^}/m.test(source));
  check('et la carte du fil le reçoit',
    source.includes('reference_title: item.referenceTitle ?? null,'));
  check('la carte de l\'écran de détail le reçoit toujours',
    source.includes('feedPost.reference_title = post.referenceTitle ?? null;'));

  // Et la carte, elle, sait déjà quoi en faire : titre présent -> titre affiché.
  const card = postReferenceCard({ referenceType: 'EVENT', referenceId: 'e-9', referenceTitle: 'Festival Ngondo' });
  check('titre affiché tel quel', card.title === 'Festival Ngondo', String(card.title));
  check('et le type reste dit', card.typeLabel === 'Événement', card.typeLabel);
});

runAll();
