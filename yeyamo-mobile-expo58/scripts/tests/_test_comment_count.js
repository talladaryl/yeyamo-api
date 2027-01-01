/**
 * C6b-2 X2 — le compteur de commentaires.
 *
 * <p>Cas réel : une publication montrait cinq commentaires et annonçait
 * « 1 commentaire ». Cause lue dans le code : `CommentsSheet.tsx:249` comptait
 * `roots.length`, c'est-à-dire les seuls commentaires RACINES, alors que la
 * liste affiche aussi les réponses.</p>
 *
 * <p>Tourne contre le VRAI `features/comments/comment-count.ts`.</p>
 *
 * Execution :  node scripts/tests/_test_comment_count.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const { visibleCommentCount, commentCountLabel } =
  require(PROJECT_ROOT + '/src/features/comments/comment-count.ts');

const { scenario, runAll } = createRunner();

/** Le cas de Daryl : un commentaire racine et quatre réponses. */
const thread = [
  { id: 'c1', parent_id: null },
  { id: 'r1', parent_id: 'c1' },
  { id: 'r2', parent_id: 'c1' },
  { id: 'r3', parent_id: 'c1' },
  { id: 'r4', parent_id: 'c1' },
];

scenario('Les réponses comptent : 1 racine + 4 réponses = 5', (check) => {
  check('cinq commentaires', visibleCommentCount(thread) === 5, String(visibleCommentCount(thread)));
  // Le defaut : `roots.length` valait 1 pour cette meme liste.
  check('ce n\'est plus le nombre de racines',
    visibleCommentCount(thread) !== thread.filter((comment) => !comment.parent_id).length);
  check('le libellé suit', commentCountLabel(visibleCommentCount(thread)) === '5 commentaires',
    commentCountLabel(visibleCommentCount(thread)));
});

scenario('Les trois libellés demandés', (check) => {
  check('aucun', commentCountLabel(0) === 'Aucun commentaire', commentCountLabel(0));
  check('un', commentCountLabel(1) === '1 commentaire', commentCountLabel(1));
  check('cinq', commentCountLabel(5) === '5 commentaires', commentCountLabel(5));
  check('une valeur absurde ne casse rien',
    commentCountLabel(-3) === 'Aucun commentaire' && commentCountLabel(Number.NaN) === 'Aucun commentaire');
});

scenario('Une liste vide compte zéro', (check) => {
  check('zéro', visibleCommentCount([]) === 0);
  check('et le dit', commentCountLabel(visibleCommentCount([])) === 'Aucun commentaire');
});

scenario('La feuille utilise la définition partagée, plus `roots.length`', (check) => {
  const sheet = fs.readFileSync(path.join(PROJECT_ROOT, 'src/components/feed/CommentsSheet.tsx'), 'utf8');

  check('le compteur vient de la définition partagée',
    /const count = visibleCommentCount\(comments\);/.test(sheet));
  check('plus aucun comptage des seules racines', !/const count = roots\.length/.test(sheet));
  check('le libellé vient de la définition partagée', /commentCountLabel\(count, language\)/.test(sheet));
  // La carte du fil et le detail etaient deja synchronises : ils incrementent le
  // cache a la creation d'un commentaire. Ce garde empeche de le perdre.
  check('le cache du fil est toujours mis à jour', /incrementFeedCommentCount\(queryClient, postId, 1\)/.test(sheet));
});

scenario('La définition du mobile est celle du serveur', (check) => {
  const repository = fs.readFileSync(path.join(PROJECT_ROOT, '..',
    'interaction-service/src/main/java/com/yeyamo_mobile/api/interaction_service/infrastructure/persistence/SpringCommentRepository.java'), 'utf8');

  // Le compte et la liste du serveur partagent le MEME filtre : statut ACTIVE,
  // auteur non masque, et aucun filtre sur `parentId` -- donc reponses comprises.
  check('le compte filtre sur le statut', /select count\(c\) from CommentEntity c[\s\S]*c\.status = :status/.test(repository));
  check('le compte ignore les auteurs masqués', /select count\(c\)[\s\S]*DeactivatedAuthorEntity d[\s\S]*d\.masked = true/.test(repository));
  check('le compte ne filtre pas les réponses',
    !/select count\(c\)[\s\S]{0,400}parentId is null/.test(repository));
});

scenario('Feed et commentaires suivent la langue active', check => {
  const { activityActionFor } = require(PROJECT_ROOT + '/src/features/events/activity-action.ts');
  const { postReferenceCard } = require(PROJECT_ROOT + '/src/features/post/post-reference.ts');
  const source = file => fs.readFileSync(path.join(PROJECT_ROOT, 'src/components', file), 'utf8');
  check('compteur anglais', [0,1,5].map(n => commentCountLabel(n, 'en')).join('|') === 'No comments|1 comment|5 comments');
  check('bouton anglais', activityActionFor('EVENT', undefined, 'en').label === 'View event');
  check('carte anglaise', postReferenceCard({referenceType:'EVENT', referenceId:'1'}, 'en').action === 'View event');
  check('abonnement du fil', source('feed/VerticalFeedItem.tsx').includes('activityActionFor(post.reference_subtype, undefined, language)'));
  check('abonnement de la carte', source('post/PostReferenceCard.tsx').includes('postReferenceCard(reference, language)'));
});
runAll();
