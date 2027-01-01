/**
 * CP 6 — présenter une œuvre.
 *
 * <p>Constats de Daryl : l'étape 1 demandait un « Identifiant artisan » à la
 * main, l'étape 3 un « Contenu culturel lié », et la publication répondait
 * « Impossible de publier l'œuvre ».</p>
 *
 * <p>Causes lues dans le code :</p>
 * <ol>
 *   <li><strong>Étape 1</strong> : le champ acceptait un UUID tapé à la main
 *       (« UUID du profil artisan »). Il n'y a pourtant qu'UN profil par compte —
 *       `GET /partners/me/artisan-profile` le résout depuis le jeton — donc rien
 *       à saisir, et rien à choisir dans une liste.</li>
 *   <li><strong>Étape 3</strong> : TROIS identifiants techniques étaient
 *       demandés — région, ville, contenu culturel — tous facultatifs côté
 *       serveur, qui ne valide que le pays.</li>
 *   <li><strong>Publication</strong> : le `catch` de l'écran de revue jetait le
 *       message du serveur et affichait une phrase générique. Et côté serveur,
 *       la `SecurityException` d'un refus d'autorisation n'avait aucun
 *       gestionnaire : elle sortait en 500 sans code.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_artwork_creation.js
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

scenario('L\'identifiant artisan ne se saisit plus : il est lu', (check) => {
  const step1 = read('src/app/(create)/artwork/basic-information.tsx');
  // Les champs RENDUS, et non les libellés cités par un commentaire.
  const fields = [...step1.matchAll(/<Input label="([^"]+)"/g)].map((match) => match[1]);
  check('les champs rendus sont exactement Titre et Description courte',
    fields.length === 2 && fields.includes('Titre') && fields.includes('Description courte'),
    fields.join(' | '));
  check('plus aucune écriture manuelle de cet identifiant',
    !/onChangeText=\{\(value\) => setDraft\(\{ artisanPartnerId/.test(step1));
  check('il vient du profil résolu par le serveur',
    step1.includes('artisan.data?.partnerId'));
  check('et le nom de l\'atelier est montré, pas son identifiant',
    step1.includes('artisan.data?.displayName'));
});

scenario('Sans profil artisan, l\'écran le dit et mène à sa création', (check) => {
  const step1 = read('src/app/(create)/artwork/basic-information.tsx');
  check('un encart nomme le prérequis', step1.includes('Profil artisan requis'));
  check('et propose de le créer', step1.includes('Créer mon profil artisan'));
  check('le lien mène au bon écran', step1.includes("router.push('/(profile)/become-artisan')"));
  check('la suite est bloquée tant qu\'il manque',
    step1.includes('hasArtisan') && step1.includes('disabled={!valid}'));

  // L'écran de création existe bien : le lien ne mène pas dans le vide.
  check('l\'écran « devenir artisan » existe',
    fs.existsSync(path.join(PROJECT_ROOT, 'src/app/(profile)/become-artisan.tsx')));
});

scenario('L\'ancrage culturel ne demande plus d\'identifiants techniques', (check) => {
  const step3 = read('src/app/(create)/artwork/culture.tsx');
  // Les libellés TELS QU'ILS SONT RENDUS, et non tels qu'un commentaire les cite :
  // un champ est une prop `label=`, pas une phrase de javadoc.
  const labels = [...step3.matchAll(/<Input label="([^"]+)"/g)].map((match) => match[1]);
  check('les champs rendus sont exactement Pays et Communauté / culture',
    labels.length === 2 && labels.includes('Pays') && labels.includes('Communauté / culture'),
    labels.join(' | '));
  check('plus aucun champ d\'identifiant technique',
    !step3.includes('setDraft({ adminLevel1Id: value })')
      && !step3.includes('setDraft({ cityId: value })')
      && !step3.includes('cultureContentId: value'));
  check('la provenance est héritée du profil artisan',
    step3.includes('artisan.data?.adminLevel1Id') && step3.includes('artisan.data?.cityId'));
  check('« Communauté / culture » reste, car elle se lit sur la fiche',
    step3.includes('Communauté / culture'));
  check('et l\'héritage est expliqué à l\'écran',
    step3.includes('reprennent celles de votre profil artisan'));
});

scenario('La publication remonte le VRAI message du serveur', (check) => {
  const review = read('src/app/(create)/artwork/review.tsx');
  check('le catch ne jette plus l\'erreur',
    !review.includes('Le serveur n’a pas accepté l’œuvre ou son offre'));
  check('le message vient du catalogue d\'erreurs', review.includes('getUserMessage(error)'));
  check('et l\'échec laisse une trace exploitable', review.includes('ARTWORK_PUBLISH_FAILED'));
  check('aucune publication optimiste : la confirmation suit le serveur',
    review.includes('Aucune publication optimiste'));
});

scenario('Le refus d\'autorisation a enfin un code traduit', (check) => {
  const codes = read('src/services/api/server-error-codes.ts');
  const messages = require('./_i18n_phrase').FR.errors.server;
  check('ARTWORK_PARTNER_FORBIDDEN est un code connu',
    codes.includes("'ARTWORK_PARTNER_FORBIDDEN'"));
  check('il est traduit', Boolean(messages.ARTWORK_PARTNER_FORBIDDEN));
  check('et il parle de l\'artisan, pas du serveur',
    /artisan/.test(messages.ARTWORK_PARTNER_FORBIDDEN));
  check('une panne du voisin garde son propre code',
    codes.includes("'UPSTREAM_UNAVAILABLE'") && Boolean(messages.UPSTREAM_UNAVAILABLE));
});

scenario('Rien n\'a été retiré du contrat envoyé au serveur', (check) => {
  const review = read('src/app/(create)/artwork/review.tsx');
  for (const field of ['artisanPartnerId', 'title', 'shortDescription', 'story', 'countryCode',
    'editionType', 'availabilityStatus', 'mediaIds', 'culturalCommunity', 'adminLevel1Id', 'cityId']) {
    check(`${field} part toujours`, review.includes(field), field);
  }
  check('le garde pays de la publication est intact',
    review.includes('artworkPublishingEnabled'));
});

runAll();
