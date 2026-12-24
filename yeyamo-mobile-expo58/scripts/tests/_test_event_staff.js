/**
 * T2-C 6 — L'équipe de contrôle : notification, droit, fenêtre, scan.
 *
 * <p><strong>Cause de C5.</strong> `StaffInvitationService.invite` enregistrait
 * l'affectation, journalisait, et n'émettait RIEN. Et notification-service ne
 * consommait pas `ticket.events` : même émis, personne ne l'aurait entendu.</p>
 *
 * <p><strong>Cause de C6.</strong> La LISTE des événements à contrôler était déjà
 * accessible à un explorateur — elle vit dans `(profile)`, sans garde — mais son
 * bouton « Scanner » menait à `(partner-dashboard)/event/{id}/ticket-scans`, et le
 * layout de ce groupe rend `<PartnerStatusScreen />` dès que
 * `canUsePartnerFeatures` est faux. D'où la demande de dossier partenaire.</p>
 *
 * Exécution :  node scripts/tests/_test_event_staff.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

const {
  staffWindowState,
  staffWindowOpensAt,
  DOORS_OPEN_BEFORE_START_HOURS,
  GRACE_AFTER_END_HOURS,
} = require(PROJECT_ROOT + '/src/features/partner-events/staff-window.ts');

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

const HOUR = 3_600_000;
const START = Date.parse('2026-12-29T23:30:00Z');
const END = Date.parse('2026-12-30T23:30:00Z');
const event = { startAt: '2026-12-29T23:30:00Z', endAt: '2026-12-30T23:30:00Z' };

scenario('Les marges de la fenêtre sont les mêmes des deux côtés', (check) => {
  check('3 heures avant le début', DOORS_OPEN_BEFORE_START_HOURS === 3);
  check('6 heures après la fin', GRACE_AFTER_END_HOURS === 6);

  // La valeur du serveur fait foi : si elle change, ce test le dit.
  const server = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/staff/StaffInvitationService.java');
  check('le serveur dit 3 heures', /DOORS_OPEN_BEFORE_START = Duration\.ofHours\(3\)/.test(server));
  check('et 6 heures', /GRACE_AFTER_END = Duration\.ofHours\(6\)/.test(server));
});

scenario('Le contrôle s\'ouvre, puis se ferme, tout seul', (check) => {
  check('bien avant, le contrôle n\'est pas ouvert', staffWindowState(event, START - 5 * HOUR) === 'before');
  check('trois heures avant, il s\'ouvre', staffWindowState(event, START - 3 * HOUR) === 'open');
  check('pendant, il est ouvert', staffWindowState(event, START + HOUR) === 'open');
  check('six heures après la fin, encore ouvert', staffWindowState(event, END + 6 * HOUR) === 'open');
  check('au-delà, il est terminé', staffWindowState(event, END + 7 * HOUR) === 'over');
  check('sans dates, l\'écran n\'affirme rien',
    staffWindowState({ startAt: null, endAt: null }) === 'unknown');
  check('l\'ouverture est annoncée à la bonne heure',
    staffWindowOpensAt(event) === new Date(START - 3 * HOUR).toISOString());
});

scenario('Le scan sort du groupe partenaire', (check) => {
  const layout = code('src/app/(staff)/_layout.tsx');
  check('le nouveau groupe n\'a aucune garde partenaire',
    !/usePartnerAccess|PartnerStatusScreen/.test(layout));

  const screen = code('src/app/(staff)/scan/[id].tsx');
  check('il sert le même écran, sans duplication', /export \{ default \} from/.test(screen));

  const list = code('src/app/(profile)/staff-events.tsx');
  check('la liste mène au nouveau groupe', /\/\(staff\)\/scan\/\$\{event\.eventId\}/.test(list));
  check('et plus au groupe gardé', !/\(partner-dashboard\)\/event\/\$\{event\.eventId\}\/ticket-scans/.test(list));
  check('hors période, elle dit à partir de quand',
    /Le contrôle sera possible à partir du \$\{formatDoualaDateTime\(staffWindowOpensAt\(event\)\)\}/.test(list));
  check('ou que c\'est terminé', /Le contrôle de cet événement est terminé/.test(list));
  check('et n\'ouvre pas la caméra hors période',
    /windowState === 'open' \|\| windowState === 'unknown' \?/.test(list));
});

scenario('Le scan dit la vraie raison de chaque refus', (check) => {
  const scans = code('src/app/(partner-dashboard)/event/[id]/ticket-scans.tsx');
  check('validé : avec la catégorie', /Catégorie \$\{ticketCategoryLabel\(response\.category\)\}/.test(scans));
  check('déjà utilisé : avec l\'heure du premier passage',
    /Premier passage le \$\{formatDoualaDateTime\(response\.usedAt\)\}/.test(scans));
  check('non membre : on dit quoi faire', /Demandez a l’organisateur de vous ajouter/.test(scans));
  check('réseau : le billet n\'a pas été validé', /Le billet n’a pas été validé/.test(scans));
});

scenario('Le droit vient de l\'équipe, et le serveur l\'applique', (check) => {
  const scanService = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/application/ScanService.java');
  check('l\'affectation active de CET événement', /existsActiveAssignment\(userId, eventId, Instant\.now\(\)\)/.test(scanService));
  check('un non-membre est refusé, et le refus est enregistré',
    /recordFailedScan\(request, ScanResult\.ACCESS_DENIED/.test(scanService));

  const controller = serverCode('ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/interfaces/rest/StaffEventsController.java');
  check('la liste ne rend que les affectations actives', /"ACTIVE"\.equals\(assignment\.getStatus\(\)\)/.test(controller));
  check('et non expirées', /getValidUntil\(\)\.isAfter\(Instant\.now\(\)\)/.test(controller));
  check('sans aucune donnée de vente', !/amount|revenue|buyer/i.test(controller));
});

runAll();
