/**
 * CP 2 — créer une publication : l'aperçu, le clavier, le brouillon.
 *
 * <p>Constat de Daryl, avec un compte partenaire APPROUVÉ : le média choisi ne
 * s'affichait pas en aperçu, et toucher le champ de description refermait
 * aussitôt le clavier.</p>
 *
 * <p>Causes lues dans le code :</p>
 * <ol>
 *   <li>Le garde du groupe `(create)` rend `&lt;Stack&gt;` <strong>ou</strong> un
 *       autre arbre selon `canCreate`, et `canCreate` exige le rôle `PARTNER`
 *       dans le jeton d'accès. Ce jeton se renouvelle sur n'importe quel 401 ;
 *       un renouvellement qui revient sans le rôle — le cas d'un partenaire tout
 *       juste approuvé — faisait remplacer le navigateur, donc DÉTRUIRE tous les
 *       écrans de création montés, avec leur état. Couvert par
 *       `_test_creation_access.js`, scénario 7.</li>
 *   <li>Une seule photo choisie passait par l'éditeur de filtres, dont
 *       « Confirmer » était désactivé tant que le contexte WebGL n'était pas
 *       ouvert : sans contexte, la seule issue était « Annuler », et la photo
 *       était perdue sans aucun message.</li>
 *   <li>Le brouillon n'était écrit que pour les médias : la légende n'était
 *       sauvée qu'à la publication, et l'élément associé jamais. Un remontage,
 *       d'où qu'il vienne, effaçait la frappe en cours.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_publication_draft.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const grant = require(PROJECT_ROOT + '/src/features/partner-dashboard/creation-access.ts');

const { scenario, runAll } = createRunner();

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
}

// ---------------------------------------------------------------------------
// La mémoire de session du droit de créer
// ---------------------------------------------------------------------------

scenario('Le souvenir du droit de créer n\'est porté que par une session', (check) => {
  grant.forgetCreationGrant();
  const daryl = grant.sessionIdentity('42', 'backend');
  const other = grant.sessionIdentity('43', 'backend');

  check('aucun droit avant d\'en avoir accordé un', grant.hasCreationGrant(daryl) === false);
  grant.rememberCreationGrant(daryl);
  check('le droit accordé est retenu', grant.hasCreationGrant(daryl) === true);
  check('un autre compte n\'en hérite pas', grant.hasCreationGrant(other) === false);

  check('la même personne en démonstration est une AUTRE session',
    grant.hasCreationGrant(grant.sessionIdentity('42', 'demo-partner')) === false);

  check('sans compte, il n\'y a pas d\'identité de session',
    grant.sessionIdentity(null, 'backend') === null
      && grant.sessionIdentity(undefined, 'backend') === null);
  check('et un droit ne s\'accorde jamais à personne',
    grant.hasCreationGrant(null) === false);

  grant.forgetCreationGrant();
  check('la déconnexion oublie le droit', grant.hasCreationGrant(daryl) === false);
});

scenario('Le souvenir ne mémorise JAMAIS un refus', (check) => {
  const source = read('src/features/partner-dashboard/creation-access.ts');
  check('une seule valeur est écrite, et c\'est un accord',
    /export function rememberCreationGrant/.test(source)
      && !/rememberCreationRefusal|rememberDenial/.test(source));

  const hook = read('src/features/partner-dashboard/useCreationAccess.ts');
  check('le souvenir n\'est écrit que sur la branche autorisée',
    /if \(access\.canUsePartnerFeatures\) \{\s*\n\s*rememberCreationGrant\(identity\);/.test(hook));
  check('et il ne vaut que si le dossier est toujours approuvé, ou en relecture',
    /hasCreationGrant\(identity\) && \(access\.isLoading \|\| access\.status === 'APPROVED'\)/.test(hook));
  check('un dossier rejeté ou suspendu retombe sur le motif qui lui correspond',
    hook.includes('reasonFor(access.status)'));
});

scenario('La garde du serveur reste la seule qui crée un droit', (check) => {
  const hook = read('src/features/partner-dashboard/useCreationAccess.ts');
  check('le mobile ne fabrique aucun rôle ni aucun statut',
    !hook.includes("'PARTNER'") && !hook.includes('setAuth'));
  const layout = read('src/app/(create)/_layout.tsx');
  check('le garde du groupe (create) est toujours en place',
    layout.includes('useCreationAccess()') && layout.includes('<PartnerStatusScreen />'));
});

// ---------------------------------------------------------------------------
// L'aperçu du média choisi
// ---------------------------------------------------------------------------

scenario('Une photo choisie n\'est jamais perdue par l\'éditeur de filtres', (check) => {
  const editor = read('src/components/media/YeyamoImageFilterEditor.tsx');

  // La photo d'origine ne demande aucun contexte graphique : ce test-la doit
  // precéder la garde `if (!gl || !ready) return;`, pas la suivre.
  const confirmBody = editor.slice(editor.indexOf('const confirm = async () =>'));
  const originalIndex = confirmBody.indexOf("if (filter === 'original') { onConfirm(asset); return; }");
  // La garde telle qu'elle est ECRITE, et non telle qu'un commentaire la cite :
  // une ligne de code commence par quatre espaces, un commentaire par « * ».
  const glGuardIndex = confirmBody.indexOf('\n    if (!gl || !ready) return;');
  check('« Confirmer » rend la photo d\'origine sans passer par WebGL',
    originalIndex !== -1 && glGuardIndex !== -1 && originalIndex < glGuardIndex,
    `original=${originalIndex} garde=${glGuardIndex}`);

  check('le bouton reste actif pour la photo d\'origine, même sans contexte',
    editor.includes("disabled={(!ready && filter !== 'original') || saving}"));

  check('une erreur de chargement propose une issue, pas seulement un constat',
    editor.includes('Utiliser la photo sans filtre'));
  check('et cette issue rend bien la photo choisie',
    /onPress=\{\(\) => onConfirm\(asset\)\}/.test(editor));

  check('« Annuler » reste disponible', editor.includes('onPress={onCancel}'));
});

scenario('Le média ajouté est écrit dans le brouillon, hors de la phase de rendu', (check) => {
  const screen = read('src/app/(create)/publication.tsx');

  // `persistDraft` etait appele DANS la fonction passee a `setMedia`. React peut
  // l'invoquer pendant un rendu, et plus d'une fois.
  check('addAssets n\'écrit plus depuis la fonction de mise à jour',
    !/setMedia\(\(current\) => \{[^}]*persistDraft/s.test(screen));
  check('addAssets calcule la liste puis l\'écrit',
    /const next = \[\.\.\.media, \.\.\.selected\]\.slice\(0, MAX_MEDIA\);[\s\S]{0,200}setMedia\(next\);[\s\S]{0,80}persistDraft\(next\);/.test(screen));
  check('removeMedia fait de même',
    /const next = media\.filter\(\(item\) => item\.uri !== uri\);[\s\S]{0,120}setMedia\(next\);[\s\S]{0,80}persistDraft\(next\);/.test(screen));
  check('l\'alerte de limite ne peut plus s\'afficher deux fois',
    !/setMedia\(\([^)]*\) => \{[\s\S]{0,200}Alert\.alert/.test(screen));
});

// ---------------------------------------------------------------------------
// Le brouillon survit à un remontage
// ---------------------------------------------------------------------------

scenario('Le brouillon survit : médias, texte et association', (check) => {
  const screen = read('src/app/(create)/publication.tsx');

  check('la légende est écrite au fil de la frappe',
    screen.includes('onChangeText={changeCaption}')
      && /const changeCaption = \(next: string\) => \{[\s\S]{0,120}persistDraft\(media, next\);/.test(screen));
  check('la légende est restaurée au montage',
    screen.includes("useState(initial.caption ?? '')"));

  check('l\'élément associé est écrit à chaque changement',
    screen.includes('persistAssociation(selection);'));
  check('l\'élément associé est restauré au montage, du bon côté',
    screen.includes('initial.association') && screen.includes("saved.kind !== 'PROVERB'"));

  const types = read('src/features/create/types.ts');
  check('le brouillon porte un champ pour l\'association', /association\?: \{ kind: string; id: string; title: string \} \| null;/.test(types));

  const store = read('src/features/create/create.store.ts');
  check('une publication réussie ne lègue pas son association à la suivante',
    /resetPublicationData[\s\S]{0,400}association: null,/.test(store));
});

scenario('Rien n\'a été retiré du formulaire ni du contrat serveur', (check) => {
  const screen = read('src/app/(create)/publication.tsx');
  check('les trois entrées média sont toujours là',
    screen.includes("selectMedia('images')") && screen.includes("selectMedia('videos')")
      && screen.includes('chooseCameraMode'));
  check('la clé d\'idempotence vit toujours', screen.includes('idempotency_key'));
  check('la reprise en trois étapes vit toujours',
    screen.includes('draft_post_id') && screen.includes('uploaded_media_ids'));
  check('la cible culturelle part toujours comme cible',
    screen.includes('linkedTarget') && screen.includes("selection.kind === 'PROVERB'"));
});

runAll();
