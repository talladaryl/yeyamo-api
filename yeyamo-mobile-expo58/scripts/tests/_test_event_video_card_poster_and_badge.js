/**
 * G1 R33 et R34 — la carte montre la miniature et le badge, et ne lit PAS ; le
 * fil et la page de l'événement, eux, lisent.
 *
 * <p><strong>Ce que la relecture a établi.</strong> Les deux comportements
 * étaient déjà en place, et le test les FIGE plutôt que de les corriger. Il y a
 * une raison de le faire maintenant : la distinction « la carte ne lit pas, le
 * détail lit » est fragile. Il suffit qu'un jour quelqu'un ajoute un
 * `VideoView` dans `EventCard` pour que dix cartes d'une liste lancent dix
 * lecteurs vidéo à l'ouverture d'Explorer — sur un téléphone d'entrée de gamme
 * et un réseau mobile camerounais, c'est la liste entière qui se bloque.</p>
 *
 * <p><strong>Les deux pièges que ce test ferme.</strong> D'abord la
 * MINIATURE : `(explore)/events.tsx` passe `mediaThumbnailUrl(cover_media_id)`,
 * la vignette générée, et non l'original — une couverture vidéo affichée comme
 * une image ne montrerait rien du tout. Ensuite le BADGE : il n'apparaît que
 * lorsque le serveur a dit `cover_media_type === 'VIDEO'`, jamais par défaut,
 * sans quoi une photo porterait un bouton de lecture qui ne lit rien.</p>
 *
 * Exécution :  node scripts/tests/_test_event_video_card_poster_and_badge.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('EventVideoCardShowsPosterAndBadgeTest');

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

const CARD = 'src/components/events/EventCard.tsx';
const LIST = 'src/app/(explore)/events.tsx';
const DETAIL = 'src/app/(events)/[id].tsx';
const BADGE = 'src/components/media/VideoPlayBadge.tsx';

scenario('La carte porte le badge, et seulement quand le serveur dit VIDEO', (check) => {
  const card = code(CARD);
  check('le badge est importé', card.includes("from '@/components/media/VideoPlayBadge'"));
  check('il est conditionné au type rendu par le serveur',
    /coverMediaType === 'VIDEO' && imageUrl \? <VideoPlayBadge \/> : null/.test(card), 'condition absente');
  // Une photo ne doit JAMAIS porter un bouton de lecture.
  check('aucun badge par défaut', !/<VideoPlayBadge \/>\s*\}?\s*$/m.test(card.replace(/\n/g, '\n')));
});

scenario('La carte ne peut PAS lire une vidéo', (check) => {
  const card = code(CARD);
  /*
   * C'est la regle la plus importante de ce test. Dix cartes visibles lanceraient
   * dix lecteurs : la liste entiere se bloquerait.
   */
  check('aucun VideoView', !/VideoView/.test(card));
  check('aucun useVideoPlayer', !/useVideoPlayer/.test(card));
  check('aucun import d’expo-video', !/from 'expo-video'/.test(card));
  check('la couverture est rendue par un composant d’IMAGE', /<Image\b/.test(card));
});

scenario('La liste passe la vignette générée, pas l’original', (check) => {
  const list = code(LIST);
  check('la vignette vient de mediaThumbnailUrl',
    /imageUrl=\{item\.cover_media_id \? mediaThumbnailUrl\(item\.cover_media_id\)/.test(list),
    'la carte afficherait un vide pour une couverture vidéo');
  check('le repli est l’URL de couverture historique',
    /: item\.cover_image_url\}/.test(list));
  check('le type de couverture est transmis',
    /coverMediaType=\{item\.cover_media_type \?\? null\}/.test(list));
});

scenario('Le badge lui-même est plat, sans emoji, et vient du composant partagé', (check) => {
  const badge = code(BADGE);
  check('aucun dégradé', !/LinearGradient|gradient/i.test(badge));
  check('l’icône vient du composant partagé', /from '@\/components\/ui\/Icon'/.test(badge));
  check('il ne capte pas les gestes', /pointerEvents="none"/.test(badge),
    'sinon il volerait l’appui destiné à la carte');
  // Le disque a un rayon total : la regle du rayon minimal de 12 vise les rectangles.
  check('le fond est un disque', /borderRadius/.test(badge));
});

scenario('La page de l’événement, elle, LIT la vidéo (R34)', (check) => {
  const detail = code(DETAIL);
  check('le badge y est aussi, tant que la lecture n’a pas commencé',
    /isVideoCover && !isActive \? <VideoPlayBadge \/> : null/.test(detail));
  /*
   * La lecture passe par `MediaCarousel`, qui porte le lecteur : la page n'a pas
   * besoin d'en ouvrir un elle-meme, et le badge s'efface des que `isActive`.
   */
  const carousel = code('src/components/media/MediaCarousel.tsx');
  check('le carrousel porte le lecteur', /useVideoPlayer/.test(carousel) && /VideoView/.test(carousel));
  check('et il ne lit que la page ACTIVE', /shouldPlay=\{isActive/.test(carousel),
    'sinon plusieurs vidéos joueraient en même temps');
});

scenario('Le fil lit aussi la vidéo (R34)', (check) => {
  const sponsored = code('src/components/feed/SponsoredFeedCard.tsx');
  check('la carte sponsorisée lit quand elle est active',
    /useVideoPlayer\([\s\S]{0,120}?isActive/.test(sponsored));
  check('et montre une affiche tant que la lecture n’a pas pris',
    /posterVisible/.test(sponsored));

  // Le fil ordinaire passe par le meme carrousel que le detail : une seule regle.
  const carousel = code('src/components/media/MediaCarousel.tsx');
  check('le carrousel accepte une affiche', /thumbnailUrl/.test(carousel));
});

scenario('La distinction carte / détail est bien une distinction, pas un oubli', (check) => {
  /*
   * Si la carte ET le detail ne lisaient ni l'un ni l'autre, les scenarios
   * ci-dessus passeraient tous sans que la video ne se lise nulle part. Ce
   * scenario interdit cette lecture-la : il EXIGE qu'un lecteur existe quelque
   * part, et qu'il ne soit pas dans la carte.
   */
  const card = code(CARD);
  const players = ['src/components/media/MediaCarousel.tsx', 'src/components/feed/SponsoredFeedCard.tsx']
    .filter((relative) => /useVideoPlayer/.test(code(relative)));
  check('au moins deux composants savent lire une vidéo', players.length >= 2,
    players.join(', '));
  check('et la carte d’Explorer n’en fait pas partie', !/useVideoPlayer/.test(card));
});

runAll();
