/**
 * G3 R13 et R35 — le carrousel des offres défile enfin.
 *
 * <p><strong>La cause racine, et elle tenait en un composant.</strong>
 * `(offers)/[id].tsx` enveloppait son `MediaCarousel` dans un
 * `TouchableOpacity` qui ne faisait RIEN — `onPress={() => undefined}`, posé
 * « en attendant » une visionneuse plein écran. Or un touchable devient le
 * répondeur du geste : il capturait le balayage horizontal avant que la
 * `FlatList` interne, qui a pourtant `pagingEnabled`, puisse le réclamer. La
 * pastille « 2/5 » s'affichait donc, figée sur la première page, et rien ne
 * défilait. C'est mot pour mot ce que décrit la recette.</p>
 *
 * <p><strong>Le même piège, sur la carte — et c'est pour cela qu'elle n'a PAS
 * reçu le même carrousel.</strong> `OfferCard` est tout entière un
 * `TouchableOpacity` : c'est elle qui ouvre l'offre. Un carrousel paginé placé
 * dedans se serait fait voler le balayage exactement de la même façon. La carte
 * reçoit donc `CardMediaStrip`, qui avance d'elle-même sans geste à disputer —
 * précisément ce que font déjà les cartes de lieu. Sur la fiche, le carrousel
 * pagine sous le doigt ; sur une carte, la bande défile seule. Les deux
 * comportements sont ceux des lieux et des événements.</p>
 *
 * <p><strong>Le cadre n'est pas touché</strong> (CORRECTION D) : la carte garde
 * son rapport 16/9 et la fiche sa hauteur fixe en points. Un scénario le
 * vérifie, pour qu'une correction du défilement ne les emporte pas.</p>
 *
 * Exécution :  node scripts/tests/_test_offer_carousel_swipeable.js
 */

'use strict';
const { emploieLaPhrase: phrase, FR } = require('./_i18n_phrase');

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('OfferCarouselIsSwipeableTest');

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

const DETAIL = 'src/app/(offers)/[id].tsx';
const CARD = 'src/components/offers/OfferCard.tsx';
const CAROUSEL = 'src/components/media/MediaCarousel.tsx';

scenario('Plus aucun touchable n’enveloppe le carrousel de la fiche', (check) => {
  const detail = code(DETAIL);
  /*
   * LA règle. Un `TouchableOpacity` autour du carrousel capture le balayage :
   * c'était le défaut, et il doit rester impossible.
   */
  check('le carrousel n’est plus enveloppé d’un touchable',
    !/<TouchableOpacity[\s\S]{0,400}?<MediaCarousel/.test(detail),
    'un touchable enveloppe encore le carrousel');
  check('plus d’appui qui ne fait rien', !/onPress=\{\(\) => undefined\}/.test(detail));
  check('le carrousel est bien là', /<MediaCarousel/.test(detail));
});

scenario('Le libellé d’accessibilité survit, porté par le carrousel', (check) => {
  const detail = code(DETAIL);
  check('le libellé est passé au carrousel',
    /<MediaCarousel[\s\S]{0,400}?accessibilityLabel=\{carouselItems\.length > 1/.test(detail),
    'le libellé a disparu avec le touchable');
  check('il dit combien d’images', phrase(detail, 'offers.carouselLabel') && detail.includes('total: carouselItems.length') && FR.offers.carouselLabel.includes('{total}'));

  const carousel = code(CAROUSEL);
  check('le carrousel accepte la propriété', /accessibilityLabel\?: string;/.test(carousel));
  check('et la pose sur son cadre',
    /<View style=\{\{ width, height \}\} testID=\{testID\} accessibilityLabel=\{accessibilityLabel\}>/
      .test(carousel));
});

scenario('Le carrousel pagine, et son compteur suit', (check) => {
  const carousel = code(CAROUSEL);
  check('il pagine page par page', /pagingEnabled/.test(carousel));
  check('il écoute la fin du défilement', /onMomentumScrollEnd=\{handleMomentumScrollEnd\}/.test(carousel));
  check('le verrou directionnel laisse le fil défiler verticalement',
    /directionalLockEnabled/.test(carousel));
  // Le compteur est pose SUR le media, pas dans la barre d'etat.
  check('le compteur a son décalage haut', /counterTopInset/.test(carousel));
  check('une image unique n’affiche aucun compteur',
    /No FlatList, no counter, no dots/.test(read(CAROUSEL)));
});

scenario('La carte montre la galerie, pas seulement la couverture', (check) => {
  const card = code(CARD);
  check('la bande des lieux est utilisée', /<CardMediaStrip/.test(card));
  check('elle reçoit la galerie', /mediaIds=\{galleryIds\}/.test(card));
  check('la couverture passe en premier',
    /\[offer\.coverMediaId, \.\.\.offer\.mediaIds\]/.test(card));
  check('et la même image n’apparaît pas deux fois', /Array\.from\(new Set\(ids\)\)/.test(card));
  // L'ancien rendu d'une seule image a disparu.
  check('plus d’image unique figée',
    !/source=\{\{ uri: mediaContentUrl\(offer\.coverMediaId\) \}\}/.test(card));
});

scenario('La carte n’a PAS de carrousel paginé, et c’est délibéré', (check) => {
  const card = code(CARD);
  /*
   * La carte entiere est un touchable : un carrousel pagine s'y ferait voler le
   * balayage, exactement comme sur la fiche avant la correction. Ce scenario
   * fige la decision -- l'ajouter ferait reapparaitre le defaut de R35.
   */
  check('la carte est bien un touchable', /<TouchableOpacity/.test(card));
  check('elle ne contient aucun carrousel paginé', !/<MediaCarousel/.test(card));
  // Et les cartes de lieu font exactement pareil : une seule regle.
  const placeCard = code('src/components/explore/TrendingPlaceCard.tsx');
  check('les cartes de lieu utilisent la même bande', /<CardMediaStrip/.test(placeCard));
  check('et pas de carrousel paginé non plus', !/<MediaCarousel/.test(placeCard));
});

scenario('Les cadres ne sont pas touchés (CORRECTION D)', (check) => {
  const card = code(CARD);
  const detail = code(DETAIL);
  // Le cadre PROPORTIONNEL des offres, sur la carte.
  check('la carte garde son rapport 16/9', /aspectRatio: 16 \/ 9/.test(card));
  check('la bande en dérive sa hauteur', /height=\{mediaWidth \* 9 \/ 16\}/.test(card));
  // La hauteur FIXE de la fiche, comme un evenement.
  check('la fiche garde sa hauteur fixe', /height=\{OFFER_COVER_HEIGHT\}/.test(detail));
  check('et son remplissage cover', /contentFit="cover"/.test(detail));
  // Ni proportion du premier media, ni repli 4:5 : les deux formes ecartees en D.
  check('aucune proportion du premier média n’est revenue',
    !/aspectRatio: \{?\s*first|firstMediaRatio/.test(detail));
});

scenario('La largeur de la bande suit celle de la liste', (check) => {
  const card = code(CARD);
  check('la largeur vient de la fenêtre', /useWindowDimensions\(\)/.test(card));
  /*
   * La liste pose 16 points de marge de chaque cote
   * (`(offers)/index.tsx:91`) : 32 au total. Une bande plus large que la carte
   * deborderait, une plus etroite laisserait un vide.
   */
  check('elle retire les deux marges de la liste', /windowWidth - 32/.test(card));
  const list = code('src/app/(offers)/index.tsx');
  check('et la liste pose bien 16 points', /padding: 16/.test(list));
});

runAll();
