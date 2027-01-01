/**
 * CP 3 — l'identité du partenaire : badge, étiquette, vues des stories.
 *
 * <p>Constats de Daryl, avec un compte partenaire APPROUVÉ : le badge certifié ne
 * s'affichait pas, la ligne sous le nom restait « @explorateur », et l'œil des
 * vues d'une story répondait « Une erreur est survenue, réessayez plus tard ».</p>
 *
 * <p>Causes lues dans le code :</p>
 * <ol>
 *   <li><strong>Badge</strong> : `GET /users/me` ne portait pas `certified`. Les
 *       identités des TIERS l'avaient depuis C5 K2 ; son propre profil, non. Et
 *       le mappage d'une story le perdait au passage, donc l'en-tête d'une story
 *       de partenaire n'en montrait pas non plus.</li>
 *   <li><strong>« @explorateur »</strong> : ce n'est pas un libellé de rôle,
 *       c'est le PSEUDO du profil, généré à l'inscription depuis le nom affiché.
 *       Le réécrire casserait les mentions, la recherche et l'adresse de
 *       partage. Décision de Daryl : le pseudo reste, une étiquette s'ajoute.</li>
 *   <li><strong>Vues d'une story</strong> : `getHiddenAccountIds` levait un
 *       `IllegalStateException` quand le jeton de service interne manquait, que
 *       le serveur rendait en 400 `INVALID_POST_OPERATION` — un code qu'aucune
 *       traduction française ne couvrait.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_partner_identity.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

function read(relative) {
  return require('./_i18n_phrase').sourceFr(fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8'));
}

// ---------------------------------------------------------------------------
// 3.1 — le badge
// ---------------------------------------------------------------------------

/*
 * T2-D D1 a REMPLACÉ la forme et le libellé de ce badge, sur décision de Daryl :
 * le disque lisse dessiné à l'icône Feather devient un sceau à bords festonnés
 * tracé en SVG, et le libellé « Partenaire certifié » devient « Compte
 * partenaire certifié ». Les trois assertions correspondantes ont donc changé
 * de cible — elles ne sont pas affaiblies : la forme est vérifiée plus
 * précisément qu'avant (douze lobes, rayon alterné), et le placement après le
 * nom est vérifié par `_test_certified_badge_placement.js`.
 */
scenario('Le badge est bleu plat, en sceau festonné, et c\'est un seul composant', (check) => {
  const badge = read('src/components/ui/CertifiedBadge.tsx');
  check('le bleu demandé est posé en constante', badge.includes("'#2563EB'"));
  // La couleur TELLE QU'ELLE EST ECRITE, et non telle qu'un commentaire la cite.
  check('il ne suit plus la couleur de marque (rouge, réservée au destructif)',
    !badge.includes('backgroundColor: colors.primary') && !badge.includes("from '@/features/theme/theme.store'"));
  check('et c\'est bien le bleu qui remplit le sceau',
    badge.includes('fill={CERTIFIED_BLUE}'));
  check('aucun dégradé', !/LinearGradient|gradient/i.test(badge));
  check('tracé en SVG, plus en icône', badge.includes("from 'react-native-svg'"));
  check('forme de sceau festonné, plus un disque',
    badge.includes('const lobes = 12;') && !badge.includes('borderRadius: diameter / 2'));
  check('il est annoncé aux lecteurs d\'écran', badge.includes("accessibilityLabel={t('ui.certifiedPartner')}") && require('./_i18n_phrase').FR.ui.certifiedPartner === 'Compte partenaire certifié');
});

scenario('Le badge s\'affiche partout où une identité de partenaire se lit', (check) => {
  const surfaces = [
    ['son propre profil', 'src/app/(tabs)/profile.tsx'],
    ['le menu du profil', 'src/app/(profile)/menu.tsx'],
    ['le profil d\'un tiers', 'src/app/(profile)/[username].tsx'],
    ['la carte du fil', 'src/components/feed/VerticalFeedItem.tsx'],
    ['le détail d\'une publication', 'src/app/(post)/[id].tsx'],
    ['un commentaire', 'src/components/comments/CommentItem.tsx'],
    ['l\'en-tête d\'une story', 'src/app/(story)/[id].tsx'],
    ['les vues d\'une story', 'src/components/story/StoryViewersSheet.tsx'],
    ['les résultats de recherche', 'src/components/social/UserSearchCard.tsx'],
    ['les abonnés et abonnements', 'src/components/social/UserListItem.tsx'],
    ['les listes de personnes', 'src/components/profile/PersonRow.tsx'],
  ];
  // T2-D D1 : deux écrans passent désormais par `NameWithBadge`, le composant
  // unique qui garantit l'ordre « nom puis badge ». Le badge s'y affiche donc
  // toujours — par ce composant, et non plus en direct.
  for (const [label, file] of surfaces) {
    const source = read(file);
    check(label, source.includes('CertifiedBadge') || source.includes('NameWithBadge'), file);
  }
});

scenario('La certification traverse chaque mappage, sans être perdue', (check) => {
  const settings = read('src/features/settings/useSettings.ts');
  check('son propre profil lit `certified` de /users/me',
    settings.includes('certified: profile.certified === true'));

  const api = read('src/features/settings/settings.api.ts');
  check('le champ est déclaré, et facultatif', /certified\?: boolean;/.test(api));

  /*
   * T2-A 1.2. La regle du badge ne vit plus dans chaque fichier.
   *
   * <p>Ces trois verifications pinglaient la COPIE de la regle dans
   * `story.api.ts` et `feed.api.ts`. C'est precisement cette duplication qui a
   * ete retiree : les trois surfaces delequent desormais a
   * `mapAuthorIdentity`, et la regle -- un compte supprime ou indisponible ne
   * porte jamais de badge -- y est verifiee une fois.</p>
   */
  const resolver = read('src/features/social/author-identity.ts');
  check('la regle du badge vit dans la resolution partagee',
    resolver.includes('certified: reachable && identity.certified === true'));
  check('un compte supprimé ou indisponible n\'en porte jamais',
    /const reachable = state === 'ACTIVE';/.test(resolver));

  const story = read('src/features/story/story.api.ts');
  check('l\'auteur d\'une story passe par la resolution partagee',
    story.includes('mapAuthorIdentity(story.authorId, identity)'));

  const feed = read('src/features/feed/feed.api.ts');
  check('le fil et les commentaires passent par le même `mapAuthor`',
    feed.includes('function mapAuthor') && feed.includes('mapAuthorIdentity(authUserId, identity)'));

  const chat = read('src/features/chat/chat.api.ts');
  check('la messagerie aussi', chat.includes('identity.certified === true'));
});

// ---------------------------------------------------------------------------
// 3.2 — le libellé
// ---------------------------------------------------------------------------

scenario('Le pseudo n\'est JAMAIS réécrit : une étiquette s\'ajoute à côté', (check) => {
  const tag = read('src/components/ui/PartnerRoleTag.tsx');
  check('l\'étiquette existe et dit « Partenaire »', tag.includes("'Partenaire'"));
  check('elle est plate, sans dégradé', !/LinearGradient|gradient/i.test(tag));
  check('border-radius 12 au minimum (rounded-xl)', tag.includes('rounded-xl'));
  check('aucune émoji', !/[\u{1F300}-\u{1FAFF}]/u.test(tag));

  const own = read('src/app/(tabs)/profile.tsx');
  check('son propre profil affiche l\'étiquette', own.includes('<PartnerRoleTag />'));
  check('et garde son pseudo tel quel', own.includes('@{data.username}'));
  const other = read('src/app/(profile)/[username].tsx');
  check('le profil d\'un tiers aussi', other.includes('<PartnerRoleTag />'));

  // Aucun écran ne doit remplacer le pseudo par un mot de rôle : les mentions,
  // la recherche et `yeyamo.app/@pseudo` s'appuient dessus.
  for (const file of ['src/app/(tabs)/profile.tsx', 'src/app/(profile)/[username].tsx',
    'src/app/(profile)/menu.tsx', 'src/components/social/UserListItem.tsx']) {
    check(`aucun « @partenaire » codé en dur dans ${path.basename(file)}`,
      !read(file).includes('@partenaire'), file);
  }
});

scenario('Le rôle se rafraîchit sans réinstallation ni reconnexion', (check) => {
  const own = read('src/app/(tabs)/profile.tsx');
  check('le renouvellement du rôle est déclenché depuis le profil',
    own.includes('usePartnerRoleSync('));
  check('et le profil se relit au retour au premier plan',
    own.includes('useAppIsActive()') && /if \(!appIsActive \|\| !isPartnerAccount\) return;/.test(own));

  const sync = read('src/features/auth/usePartnerRoleSync.ts');
  check('le renouvellement part aussi au retour au premier plan',
    sync.includes('useAppIsActive()') && sync.includes('if (!appIsActive) return;'));
  check('et il est borné : aucune boucle', sync.includes('attempted.current.has(key)'));
});

// ---------------------------------------------------------------------------
// 3.3 — les vues d'une story
// ---------------------------------------------------------------------------

scenario('Les vues d\'une story ont enfin un message quand ça échoue', (check) => {
  const codes = read('src/services/api/server-error-codes.ts');
  const messages = require('./_i18n_phrase').FR.errors.server;
  for (const code of ['STORY_VIEWERS_FORBIDDEN', 'UPSTREAM_UNAVAILABLE', 'INVALID_POST_OPERATION']) {
    check(`${code} est un code connu`, codes.includes(`'${code}'`));
  }
  check('un refus de droit se dit en français',
    messages.STORY_VIEWERS_FORBIDDEN.includes("Seul l'auteur d'une story voit qui l'a vue."));
  check('un service en aval indisponible se dit en français, avec l\'idée de réessayer',
    /Réessayez/.test(messages.UPSTREAM_UNAVAILABLE));

  const sheet = read('src/components/story/StoryViewersSheet.tsx');
  check('aucune vue affiche une phrase, pas un vide',
    sheet.includes('Personne n’a encore vu cette story.'));
});

scenario('Un échec d\'identités ne fait pas disparaître les vues', (check) => {
  const api = read('src/features/story/story.api.ts');
  check('la résolution des noms est rattrapée',
    /catch \(error\) \{[\s\S]{0,200}STORY_VIEWERS_IDENTITY_ERROR/.test(api));
  check('et la vue reste affichée avec un nom de repli',
    api.includes('fallbackUser(row.viewerId).display_name'));
  check('un compte supprimé est nommé comme tel', api.includes("'Compte supprimé'"));
});

runAll();
