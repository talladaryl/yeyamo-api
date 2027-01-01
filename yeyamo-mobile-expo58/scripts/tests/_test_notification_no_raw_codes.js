/**
 * AP 3.1 — plus aucun code brut à l'écran des notifications.
 *
 * <p><strong>Ce que la production a montré.</strong> La liste des notifications
 * affichait « BOOKING_CONFIRMED » et « EVENT_REGISTRATION_RECEIVED » en toutes
 * lettres. La cause est côté serveur : `JpaTemplateAdapter.render` retombe sur le
 * modèle `default`, dont le corps est <code>{{message}}</code>, et
 * `EventNotificationPolicy.variables` posait `message = notificationType`. Les
 * dix-neuf types sans modèle affichaient donc leur CODE.</p>
 *
 * <p><strong>Pourquoi un rattrapage côté mobile.</strong> Le titre et le corps
 * sont rendus À L'ÉCRITURE et stockés dans la ligne de notification : les
 * notifications déjà créées en production portent le code pour toujours. Les
 * corriger demanderait une migration sur la table `notifications`, qui exige
 * l'accord écrit de Daryl. `notification-text.ts` les rattrape à l'affichage,
 * sans rien toucher en base.</p>
 *
 * <p>Il vérifie aussi la règle du harnais demandée par 3.1 : aucun texte en
 * majuscules avec un tiret bas dans un titre affiché.</p>
 *
 * Exécution :  node scripts/tests/_test_notification_no_raw_codes.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('AP 3.1 — aucun code brut');

const { notificationText, looksTechnical, UNKNOWN_NOTIFICATION } =
  require(PROJECT_ROOT + '/src/features/notifications/notification-text.ts');

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, 'src', relative), 'utf8');
}
function readServer(relative) {
  return fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8');
}

/** Un code de machine : majuscules et tiret bas. C'est la règle du harnais. */
const SCREAMING_SNAKE = /^[A-Z][A-Z0-9]*(_[A-Z0-9]+)+$/;

scenario('Un code brut devient une phrase, type par type', (check) => {
  // Les deux que Daryl a photographiés.
  const booking = notificationText('BOOKING_CONFIRMED', 'YeYamo', 'BOOKING_CONFIRMED');
  check('la réservation confirmée a un titre lisible', booking.title === 'Réservation confirmée');
  check('et un corps chaleureux', booking.body.startsWith('C’est confirmé.'));

  const signup = notificationText('EVENT_REGISTRATION_RECEIVED', 'YeYamo', 'EVENT_REGISTRATION_RECEIVED');
  check('la nouvelle inscription aussi', signup.title === 'Nouvelle inscription');
  check('son corps ne contient plus le code', !signup.body.includes('EVENT_REGISTRATION_RECEIVED'));
});

scenario('Les dix-neuf types ont tous un texte, et aucun ne reste un code', (check) => {
  const { FR, EN } = require('./_i18n_phrase');
  const expected = [
    'BOOKING_CONFIRMED', 'BOOKING_CANCELLED', 'BOOKING_COMPLETED',
    'EVENT_REGISTRATION_RECEIVED', 'EVENT_REGISTRATION_CANCELLED', 'EVENT_INVITATION',
    'EVENT_CANCELLED', 'EVENT_COMPLETED',
    'CULTURE_CONTRIBUTION_APPROVED', 'CULTURE_CONTRIBUTION_REJECTED', 'TRANSLATION_VERIFIED',
    'CHALLENGE_STARTED', 'CHALLENGE_RESULT',
    'ARTWORK_LIKED', 'ARTWORK_SOLD', 'ARTWORK_ORDER_CREATED', 'ARTWORK_ORDER_UPDATED',
    'ARTISAN_FOLLOWED', 'AUTHENTICITY_VERIFIED',
  ];
  check('les dix-neuf sont déclarés', expected.every((type) => FR.notifications.templates[type] && EN.notifications.templates[type]));

  const bad = expected.filter((type) => {
    const text = notificationText(type, type, type);
    return SCREAMING_SNAKE.test(text.title.trim()) || SCREAMING_SNAKE.test(text.body.trim());
  });
  check('aucun ne rend un code', bad.length === 0, bad.join(', '));

  const empty = expected.filter((type) => {
    const text = notificationText(type, '', '');
    return !text.title || !text.body;
  });
  check('aucun ne laisse une ligne vide', empty.length === 0, empty.join(', '));
});

scenario('Un type inconnu affiche « Nouvelle activité »', (check) => {
  const unknown = notificationText('UN_TYPE_QUE_PERSONNE_N_A_ECRIT', 'YeYamo', 'UN_TYPE_QUE_PERSONNE_N_A_ECRIT');
  check('le titre est « Nouvelle activité »', unknown.title === 'Nouvelle activité');
  check('le corps est une phrase', unknown.body === UNKNOWN_NOTIFICATION.body);
  check('le corps parle de YeYamo', unknown.body.includes('YeYamo'));

  // Un type absent et un corps vide donnent la même chose : jamais une carte muette.
  const nothing = notificationText(null, null, null);
  check('un type absent retombe au même endroit', nothing.title === 'Nouvelle activité');
});

scenario('Une phrase du serveur passe INTACTE', (check) => {
  // Le point délicat : les modèles portent des variables déjà remplies — le nom
  // d'un événement, celui d'un lieu. Les écraser par un texte générique ferait
  // perdre de l'information, et c'est exactement ce qu'il ne faut pas faire.
  const real = notificationText(
    'EVENT_STAFF_INVITED',
    'Équipe de contrôle',
    'Vous avez été ajouté à l’équipe de contrôle de « Nuit du Makossa » (12 janvier).',
  );
  check('le titre du serveur est conservé', real.title === 'Équipe de contrôle');
  check('le corps du serveur est conservé', real.body.includes('Nuit du Makossa'));

  // « YeYamo » n'est pas une chaîne de machine : c'est le titre voulu du repli.
  const branded = notificationText('TICKET_REMINDER', 'YeYamo', 'Rappel : votre billet vous attend.');
  check('« YeYamo » reste un titre valable', branded.title === 'YeYamo');
});

scenario('looksTechnical reconnaît les trois formes, et rien d\'autre', (check) => {
  check('un code en majuscules', looksTechnical('BOOKING_CONFIRMED') === true);
  check('un type en points', looksTechnical('interaction.like.added') === true);
  check('un texte vide', looksTechnical('   ') === true);
  check('un texte absent', looksTechnical(undefined) === true);

  check('une phrase française passe', looksTechnical('Réservation confirmée') === false);
  check('« YeYamo » passe', looksTechnical('YeYamo') === false);
  check('un titre avec un deux-points passe', looksTechnical('Rappel : Nuit du Makossa') === false);
  check('un mot en majuscules SANS tiret bas passe', looksTechnical('YEYAMO') === false);
});

scenario('L\'écran passe bien par le rattrapage', (check) => {
  const api = read('features/notifications/notifications.api.ts');
  check('mapNotification appelle notificationText',
    /const text = notificationText\(item\.eventType, item\.title, item\.body\);/.test(api));
  check('le titre vient du rattrapage', /title: text\.title,/.test(api));
  check('le corps aussi', /content: text\.body,/.test(api));
  check('plus aucun passage direct du titre du serveur', !/^\s*title: item\.title,/m.test(api));
  check('ni du corps', !/content: item\.body,/.test(api));
});

scenario('Règle du harnais : aucun titre affiché n\'est en majuscules avec un tiret bas', (check) => {
  // La règle demandée par 3.1, appliquée aux textes que le mobile peut produire.
  const { FR, EN } = require('./_i18n_phrase');
  const titles = [FR, EN].flatMap(d => Object.values(d.notifications.templates).map(item => item.title));
  check('des titres ont bien été lus', titles.length >= 40, `${titles.length} titres`);
  const offending = titles.filter((title) => SCREAMING_SNAKE.test(title.trim()));
  check('aucun titre n\'est un code', offending.length === 0, offending.join(', '));

  // Et côté serveur, les modèles de V16 : même règle, sur la source SQL.
  const sql = readServer('notification-service/src/main/resources/db/migration/V16__human_notification_templates.sql');
  const rows = [...sql.matchAll(/\('[0-9a-f-]{36}', '[^']*', '[^']*', '[^']*', '((?:[^']|'')*)'/g)]
    .map((match) => match[1].replace(/''/g, "'"));
  check('V16 insère bien des modèles', rows.length >= 80, `${rows.length} lignes`);
  const rawTitles = rows.filter((title) => SCREAMING_SNAKE.test(title.trim()));
  check('aucun titre de V16 n\'est un code', rawTitles.length === 0, rawTitles.join(', '));
});

scenario('Le texte du mobile et celui du serveur disent la même chose', (check) => {
  // Une ancienne notification rattrapée par le mobile et une nouvelle rendue par
  // le serveur doivent se lire pareil : sinon la liste mélange deux voix.
  const sql = readServer('notification-service/src/main/resources/db/migration/V16__human_notification_templates.sql');
  const sample = [
    ['BOOKING_CONFIRMED', 'Réservation confirmée'],
    ['EVENT_REGISTRATION_RECEIVED', 'Nouvelle inscription'],
    ['ARTWORK_SOLD', 'Œuvre vendue'],
    ['AUTHENTICITY_VERIFIED', 'Authenticité vérifiée'],
  ];
  const mismatched = sample.filter(([type, title]) => {
    const mobile = notificationText(type, type, type);
    return mobile.title !== title || !sql.includes(`'${type}', 'IN_APP', 'fr', '${title}'`);
  });
  check('les titres concordent', mismatched.length === 0, mismatched.map((m) => m[0]).join(', '));

  const body = notificationText('ARTWORK_SOLD', 'X_Y', 'X_Y').body;
  check('les corps aussi', sql.includes(body.replace(/'/g, "''")), body);
});

scenario('Le repli du serveur dit la même chose que celui du mobile', (check) => {
  const java = readServer('notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/domain/UnknownNotificationText.java');
  check('le serveur dit « Nouvelle activité »', java.includes('"Nouvelle activité"'));
  check('et « New activity » en anglais', java.includes('"New activity"'));
  check('le mobile dit la même chose', UNKNOWN_NOTIFICATION.title === 'Nouvelle activité');

  const policy = readServer('notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/messaging/EventNotificationPolicy.java');
  check('la politique ne repose plus le code dans {{message}}',
    !/variables\.putIfAbsent\("message", notificationType\);/.test(policy));
});

scenario('Le repli suit la langue et préserve le contenu personnalisé', check => {
  const type = 'BOOKING_CONFIRMED';
  check('anglais', notificationText(type, type, type, 'en').title === 'Booking confirmed');
  check('français', notificationText(type, type, type, 'fr').title === 'Réservation confirmée');
  check('contenu intact', notificationText(type, type, 'Kribi', 'en').body === 'Kribi');
  check('type inconnu', notificationText('NEW_TYPE', '', '', 'en').title === 'New activity');
});

runAll();
