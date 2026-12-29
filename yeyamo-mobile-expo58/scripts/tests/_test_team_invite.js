/**
 * H2 1.4 - La saisie de l'étape « Équipe ».
 *
 * <p>Ce que ces scénarios tiennent : qu'un « @identifiant » et une adresse
 * e-mail soient distingués sans ambiguïté, parce que le serveur n'a pas le même
 * contrat pour les deux, et que le message affiché après l'envoi ne laisse pas
 * deviner si une adresse a un compte YeYamo.</p>
 */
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

const {
  readTeamInvite,
  teamInviteSentMessage,
  teamInviteHint,
  TEAM_INVITE_HELPER,
} = require('../../src/features/partner-events/team-invite.ts');

const { scenario, runAll } = createRunner('H2 1.4 - invitation d’équipe');

scenario('Un @identifiant est reconnu, avec ou sans le @', () => {
  const withAt = readTeamInvite('@scanneur-officiel');
  assert.equal(withAt.kind, 'HANDLE');
  assert.equal(withAt.value, 'scanneur-officiel', 'le @ ne doit pas partir au serveur');
  assert.equal(withAt.submittable, true);

  const withoutAt = readTeamInvite('scanneur_officiel');
  assert.equal(withoutAt.kind, 'HANDLE');
  assert.equal(withoutAt.value, 'scanneur_officiel');
  assert.equal(withoutAt.submittable, true);
});

scenario('Une adresse e-mail est reconnue comme telle', () => {
  const email = readTeamInvite('  Scanneur@Exemple.Test  ');
  assert.equal(email.kind, 'EMAIL');
  assert.equal(email.value, 'scanneur@exemple.test', 'normalisée avant l’envoi');
  assert.equal(email.submittable, true);
});

scenario('Une adresse incomplète n’est pas envoyable, et le dit', () => {
  const partial = readTeamInvite('scanneur@exemple');
  assert.equal(partial.kind, 'EMAIL');
  assert.equal(partial.submittable, false);
  assert.equal(teamInviteHint(partial), 'Cette adresse e-mail semble incomplète.');
});

scenario('Un identifiant trop court n’est pas envoyable', () => {
  const tooShort = readTeamInvite('@ab');
  assert.equal(tooShort.kind, 'HANDLE');
  assert.equal(tooShort.submittable, false);
  assert.ok(teamInviteHint(tooShort).includes('trois caractères'));
});

scenario('Un identifiant avec un espace ou un point n’est pas un identifiant valide', () => {
  assert.equal(readTeamInvite('@scanneur officiel').submittable, false);
  // Un point sans « @ » : ce n'est ni une adresse, ni un identifiant.
  const dotted = readTeamInvite('jean.dupont');
  assert.equal(dotted.kind, 'HANDLE');
  assert.equal(dotted.submittable, false, 'le serveur ne porte pas de point dans ses identifiants');
});

scenario('Une saisie vide n’est jamais envoyable', () => {
  const empty = readTeamInvite('   ');
  assert.equal(empty.kind, 'UNKNOWN');
  assert.equal(empty.submittable, false);
  assert.equal(teamInviteHint(empty), null, 'rien à reprocher tant que rien n’est tapé');
});

scenario('Le message d’une adresse ne révèle pas si le compte existe', () => {
  const message = teamInviteSentMessage('EMAIL');
  assert.ok(message.includes('Si cette adresse a déjà un compte'));
  assert.ok(message.includes('Sinon'), 'les deux cas doivent être couverts par la même phrase');
  // Rien dans le message ne tranche : c'est précisément ce que T2-D 5.1 protège.
  assert.ok(!/n'a pas de compte|n’a pas de compte/.test(message));
});

scenario('Le message d’un @identifiant dit que l’accès est effectif', () => {
  const message = teamInviteSentMessage('HANDLE');
  assert.ok(message.includes('contrôler les billets'));
  assert.ok(!message.includes('Si cette adresse'), 'un compte existe forcément dans ce cas');
});

scenario('L’aide du champ nomme les deux saisies possibles', () => {
  assert.ok(TEAM_INVITE_HELPER.includes('@identifiant'));
  assert.ok(TEAM_INVITE_HELPER.includes('e-mail'));
});

// ---- l'étape « Équipe » du parcours de création ---------------------------

scenario('L’étape « Équipe » s’intercale avant l’aperçu', () => {
  const screen = code('src/app/(partner-dashboard)/events/create.tsx');
  assert.ok(screen.includes('const TOTAL_STEPS = 6;'), 'six étapes désormais');
  assert.ok(
    // F2.1 : l'etape des medias s'appelle desormais « Photos ou video », une
    // video etant acceptee a la place des photos. L'ORDRE, lui, ne change pas :
    // c'est ce que ce test verifie.
    screen.includes("'Informations', 'Date et lieu', 'Billets', 'Photos ou vidéo', 'Équipe', 'Aperçu et publication'"),
    'l’équipe vient après les photos et avant l’aperçu',
  );
  // L'aperçu a suivi : il est à l'étape 6, et non plus à la 5.
  assert.ok(screen.includes('{step === 6 ? ('), 'l’aperçu est passé à l’étape 6');
});

scenario('Les deux écrans partagent le même composant', () => {
  const creation = code('src/app/(partner-dashboard)/events/create.tsx');
  const dashboard = code('src/app/(partner-dashboard)/events/[id]/staff.tsx');
  assert.ok(creation.includes('<EventTeamInvite eventId={eventId} />'));
  assert.ok(dashboard.includes('<EventTeamInvite eventId={eventId} />'));
  // L'ancien formulaire limité à l'adresse a disparu du tableau de bord.
  assert.ok(!dashboard.includes('useAddStaffByEmail'), 'plus de chemin e-mail en dur');
  assert.ok(
    !dashboard.includes('La personne doit déjà avoir un compte YeYamo.'),
    'cette aide était fausse depuis T2-D 5.1 : l’invitation est gardée jusqu’à l’inscription',
  );
});

scenario('Une invitation qui échoue ne bloque pas la création', () => {
  const component = code('src/components/partner-events/EventTeamInvite.tsx');
  // L'échec est gardé dans l'état local du composant : aucun rappel vers l'écran.
  assert.ok(component.includes('setFailure(getUserMessage(error))'));
  assert.ok(!/onFailure|onError=/.test(component), 'rien ne remonte à l’appelant');

  const creation = code('src/app/(partner-dashboard)/events/create.tsx');
  // L'étape « Équipe » n'impose aucune condition pour continuer.
  assert.ok(
    creation.includes("        : step === 4 ? readyIds.length > 0"),
    'la dernière condition reste celle des photos',
  );
  // La chaîne `stepValid` elle-même, et non le rendu, où `step === 5` affiche
  // bien le composant : l'étape ne doit imposer aucune condition pour continuer.
  const validity = creation.slice(creation.indexOf('const stepValid ='));
  const chain = validity.slice(0, validity.indexOf(';'));
  assert.ok(!chain.includes('step === 5'), 'l’étape Équipe n’ajoute aucune condition de validité');
  assert.ok(chain.trimEnd().endsWith(': true'), 'au-delà des photos, tout est valide');
});

// ---- le serveur : un seul rôle, une fenêtre qui s'éteint ------------------

scenario('Le serveur n’accorde que le contrôle des billets, par les deux chemins', () => {
  const service = serverCode(
    'ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/staff/StaffInvitationService.java');
  // Les deux invitations passent par la même constante de rôle et la même fenêtre.
  assert.ok(service.includes('public PartnerTicketController.StaffByEmailResponse inviteByHandle('));
  assert.ok(
    (service.match(/PARTNER_ROLE, window\.from\(\), window\.until\(\)/g) ?? []).length === 2,
    'la fenêtre de T2-C s’applique aux deux chemins',
  );
  assert.ok(!/log\.(info|warn)\([^)]*handle/.test(service), 'aucun identifiant dans le journal');
});

scenario('La route interne de résolution ne rend que l’identifiant de compte', () => {
  const controller = serverCode(
    'user-service/src/main/java/com/yeyamo_mobile/api/user_service/interfaces/rest/InternalUserActivityController.java');
  assert.ok(controller.includes('@GetMapping("/by-handle")'));
  assert.ok(controller.includes('public record HandleOwner(String authUserId) {}'),
    'ni nom, ni avatar, ni visibilité');
  assert.ok(controller.includes('@RequestMapping("/internal/users")'),
    'sous /internal/**, donc derrière le jeton interne et hors de la passerelle');
});

scenario('La liste d’équipe montre un nom, pas un identifiant de compte', () => {
  const controller = serverCode(
    'ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/PartnerTicketController.java');
  // La cause racine : `UUID.fromString` sur un identifiant de compte numérique.
  assert.ok(!controller.includes('UUID.fromString(x.getUserId())'),
    'un user_id d’affectation est un identifiant de compte, pas un UUID de profil');
  assert.ok(controller.includes('staffInvitations.displayNames('),
    'les noms passent par la route interne qui prend des identifiants de compte');
  // Et l'écran lit bien ce champ-là.
  const api = code('src/features/partner-events/staff.api.ts');
  assert.ok(api.includes('displayName: member.displayName'));
});

runAll();
