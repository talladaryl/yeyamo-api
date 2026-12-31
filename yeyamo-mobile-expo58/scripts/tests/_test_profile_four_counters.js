/**
 * G3 R55 — les quatre compteurs, dans le même ordre, sur les deux écrans.
 *
 * <p><strong>Ce que montraient les deux écrans.</strong></p>
 *
 * <ul>
 *   <li>son propre profil (`(tabs)/profile.tsx:243`) : Abonnements, Abonnés,
 *       « J'aime » — formatés par `formatCompteFr` ;</li>
 *   <li>le profil public (`(profile)/[username].tsx:225`) : Abonnements,
 *       Abonnés, Publications — formatés par un `K` écrit sur place.</li>
 * </ul>
 *
 * <p>Ni le même jeu de compteurs, ni le même ordre, ni le même formateur. Et
 * aucun des deux n'en avait quatre.</p>
 *
 * <p><strong>Le défaut de fond, et il était dans les DEUX écrans.</strong>
 * `posts_count` du profil public valait `publicPosts.data?.length` — la
 * longueur de la page déjà chargée, plafonnée à 50 par la route. Un compte de
 * deux cents publications affichait « 50 ». C'est exactement ce que P4 avait
 * constaté sur son propre profil (`publications_count` valait la taille de la
 * page), et c'est pourquoi P4 avait RETIRÉ le compteur au lieu de le réparer.
 * Il revient avec un vrai total, compté par content-service.</p>
 *
 * <p><strong>Ce qui était déjà là, et que je n'ai pas refait.</strong> La route
 * des j'aime reçus par identifiant existait déjà
 * (`InteractionController:71-79`), et elle respecte le blocage — elle rend zéro
 * quand le spectateur a masqué ce compte. Seul le mobile ne l'appelait pas.</p>
 *
 * Exécution :  node scripts/tests/_test_profile_four_counters.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('OwnAndPublicProfileShowSameFourCountersTest');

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

const COMPONENT = 'src/components/profile/ProfileCounters.tsx';
const OWN = 'src/app/(tabs)/profile.tsx';
const PUBLIC = 'src/app/(profile)/[username].tsx';

const { formatCompteFr } = require(PROJECT_ROOT + '/src/utils/format.ts');

scenario('L’ordre est celui de la recette, et il vit dans le composant', (check) => {
  const component = code(COMPONENT);
  const order = ['Publications', 'Abonnés', 'Abonnements', 'J’aime reçus']
    .map((label) => component.indexOf(`label="${label}"`));
  check('les quatre libellés sont là', order.every((at) => at > 0), order.join(','));
  check('Publications avant Abonnés', order[0] < order[1]);
  check('Abonnés avant Abonnements', order[1] < order[2]);
  check('Abonnements avant J’aime reçus', order[2] < order[3]);
  /*
   * L'ordre ne se discute pas au point d'appel : les ecrans fournissent des
   * nombres, pas une disposition. C'est ce qui rend la divergence impossible.
   */
  check('les appelants ne passent aucun ordre',
    !/label="Publications"/.test(code(OWN)) && !/label="Publications"/.test(code(PUBLIC)));
});

scenario('Les deux écrans passent par le MÊME composant', (check) => {
  for (const [relative, quoi] of [[OWN, 'son propre profil'], [PUBLIC, 'le profil public']]) {
    const source = code(relative);
    check(`${quoi} importe le composant partagé`,
      source.includes("from '@/components/profile/ProfileCounters'"), relative);
    check(`${quoi} le rend`, /<ProfileCounters/.test(source), relative);
  }
  // Les deux anciennes implementations ont disparu.
  check('plus de Stat maison sur son propre profil',
    !/<Stat value=\{stats\.data\?\.following_count\}/.test(code(OWN)));
  check('plus de ProfileMetric maison sur le profil public',
    !/<ProfileMetric value=\{profile\.following_count\}/.test(code(PUBLIC)));
});

scenario('Un seul formateur, et il rend un tiret plutôt qu’un zéro faux', (check) => {
  const component = code(COMPONENT);
  check('le composant utilise formatCompteFr', /formatCompteFr\(value\)/.test(component));
  check('et le profil public n’a plus son formateur K',
    !/value > 999 \? `\$\{\(value \/ 1000\)\.toFixed/.test(code(PUBLIC)));

  /*
   * « 0 abonne » pour quelqu'un qui en a quarante est une contre-verite. Tant
   * que la reponse n'est pas arrivee, c'est un tiret.
   */
  check('null rend un tiret', formatCompteFr(null) === '—', String(formatCompteFr(null)));
  check('undefined aussi', formatCompteFr(undefined) === '—');
  check('zéro reste zéro', formatCompteFr(0) === '0');
  check('et les milliers se lisent', formatCompteFr(12_400) === '12,4 k', formatCompteFr(12_400));
});

scenario('Les deux chiffres manquants viennent du même crochet', (check) => {
  const hooks = code('src/features/profile/useProfile.ts');
  check('le crochet existe', /export function useProfileCounters\(/.test(hooks));
  check('il part des deux appels ENSEMBLE',
    /Promise\.all\(\[\s*fetchAuthorPostCount/.test(hooks),
    'les enchaîner doublerait l’attente');
  check('il est désactivé sans identifiant', /enabled: Boolean\(id\) && !isDemo/.test(hooks));

  for (const [relative, quoi] of [[OWN, 'son propre profil'], [PUBLIC, 'le profil public']]) {
    check(`${quoi} appelle useProfileCounters`, /useProfileCounters\(/.test(code(relative)), relative);
  }
  // Le profil public l'appelle sur l'identifiant d'AUTEUR, le meme que ses
  // publications : un autre identifiant compterait les publications d'un autre.
  check('le profil public utilise l’identifiant d’auteur',
    /useProfileCounters\(searchResult\?\.content_author_id\)/.test(code(PUBLIC)));
});

scenario('Le compte de publications est un COMPTAGE, plus une longueur de page', (check) => {
  const publicScreen = code(PUBLIC);
  check('la longueur de page a disparu',
    !/posts_count: publicPosts\.data\?\.length/.test(publicScreen),
    'le compteur dit encore la page, pas le total');
  check('il vient du comptage', /posts_count: counters\.data\?\.publications/.test(publicScreen));

  // Et la route de comptage existe, avec les memes regles de visibilite.
  const controller = serverCode('content-service/src/main/java/com/yeyamo_mobile/api/'
    + 'content_service/interfaces/rest/PostController.java');
  check('content-service expose le comptage',
    /@GetMapping\("\/authors\/\{authorId\}\/count"\)/.test(controller));
  check('et il applique la MÊME règle de visibilité que la liste',
    /publicCountByAuthor[\s\S]{0,400}?users\.canSeeAuthorContent\(viewer,authorId\)/.test(controller));
  check('un compte fermé rend zéro, pas le vrai nombre',
    /return new AuthorPostCountResponse\(authorId,0L\);/.test(controller));
  // Un agregat, jamais une liste de personnes.
  check('la réponse ne porte qu’un identifiant et un nombre',
    /public record AuthorPostCountResponse\(String authorId,long count\)\{\}/.test(controller));
});

scenario('Les j’aime reçus respectent le blocage, et c’était déjà le cas', (check) => {
  const controller = serverCode('interaction-service/src/main/java/com/yeyamo_mobile/api/'
    + 'interaction_service/interfaces/rest/InteractionController.java');
  check('la route par identifiant existe',
    /@GetMapping\("\/users\/\{userId\}\/likes-received"\)/.test(controller));
  /*
   * Elle etait deja la, et elle rendait deja zero pour un compte masque : rien
   * n'a ete ajoute cote serveur pour ce compteur. Seul le mobile ne l'appelait
   * pas -- il n'avait que la variante `/me`.
   */
  check('elle rend zéro pour un compte masqué',
    /hiddenAuthors\.hiddenFor\(viewer\)\.contains\(userId\)[\s\S]{0,120}?LikesReceivedResponse\(userId,0L\)/
      .test(controller));
  const api = code('src/features/profile/profile.api.ts');
  check('le mobile l’appelle enfin',
    /\/interactions\/users\/\$\{encodeURIComponent\(userId\)\}\/likes-received/.test(api));
  check('un échec rend null, jamais zéro', /return null;/.test(api));
});

scenario('La visibilité et le blocage ferment TOUS les compteurs', (check) => {
  const publicScreen = code(PUBLIC);
  /*
   * Un profil ferme n'affiche AUCUN compteur -- pas des zeros. Afficher
   * « 0 abonne » pour un compte qui en a quarante serait une contre-verite, et
   * afficher le vrai nombre serait une fuite.
   */
  check('aucun compteur sur un profil fermé',
    /profile\.content_visible === false\s*\n?\s*\? null/.test(publicScreen),
    'le garde de visibilité a disparu');
  check('et le composant est dans la branche ouverte',
    /: <ProfileCounters/.test(publicScreen));
});

scenario('Un compteur qui mène quelque part est une vraie cible', (check) => {
  const component = code(COMPONENT);
  check('44 points quand il est touchable', /minHeight: 44/.test(component));
  check('et une marge de frappe', /hitSlop=/.test(component));
  check('un compteur sans action n’est PAS un bouton',
    /if \(!onPress\) \{\s*\n\s*return <View/.test(component),
    'un bouton désactivé s’annoncerait quand même comme un bouton');
  check('son libellé d’accessibilité dit la valeur',
    /accessibilityLabel=\{`\$\{label\} : \$\{formatCompteFr\(value\)\}`\}/.test(component));
});

runAll();
