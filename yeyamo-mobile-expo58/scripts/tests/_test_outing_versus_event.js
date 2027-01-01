/**
 * T2-C 2.1, 2.2 et 2.4 — Séparer la sortie de l'événement.
 *
 * <p><strong>Cause de C2.</strong> L'écran de l'activité lisait DÉJÀ la vraie
 * billetterie — `useEventTickets` sur la route publique, drapeau
 * `ticketing_enabled` vrai par défaut — mais seulement pour afficher des
 * MESURES : « À partir de », « Types », « Places restantes ». Le BOUTON, lui,
 * était décidé sur `event.ticket_types`, un champ que l'API réelle ne renseigne
 * jamais, son unique producteur étant `mockData.ts:68`. La branche billetterie
 * et ses boutons ne s'affichaient donc jamais en session réelle : toute
 * activité, sortie comme événement, montrait « Participer » / « Se désinscrire ».
 * La donnée était là ; rien ne la transformait en action.</p>
 *
 * Exécution :  node scripts/tests/_test_outing_versus_event.js
 */

'use strict';
const { emploieLaPhrase: phrase, FR } = require('./_i18n_phrase');

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

const {
  decidePrimaryAction,
  resolveActivityKind,
  feedActionLabel,
  isActivityClosed,
} = require(PROJECT_ROOT + '/src/features/events/activity-action.ts');
const { postReferenceCard } = require(PROJECT_ROOT + '/src/features/post/post-reference.ts');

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

const freeTicket = { id: 't1', name: 'VIP', price: 0, remaining: 500, available: true };
const paidTicket = { id: 't2', name: 'Premium', price: 15000, remaining: 20, available: true };
const soldOut = { id: 't3', name: 'Standard', price: 0, remaining: 0, available: false };

scenario('Le type d\'activité est résolu, jamais indéfini', (check) => {
  check('le serveur fait foi', resolveActivityKind({ activityKind: 'EVENT', organizerType: 'EXPLORER' }) === 'EVENT');
  check('sans lui, la même règle que le serveur : partenaire → événement',
    resolveActivityKind({ activityKind: null, organizerType: 'PARTNER' }) === 'EVENT');
  check('explorateur → sortie', resolveActivityKind({ activityKind: null, organizerType: 'EXPLORER' }) === 'OUTING');
  check('rien du tout → sortie, le modèle le plus restrictif', resolveActivityKind({}) === 'OUTING');
});

scenario('Une sortie dit « Participer », jamais « S\'inscrire »', (check) => {
  const fresh = decidePrimaryAction({ activityKind: 'OUTING', isParticipating: false });
  check('le libellé est « Participer »', fresh.label === 'Participer' && fresh.kind === 'participate');
  const joined = decidePrimaryAction({ activityKind: 'OUTING', isParticipating: true });
  check('puis « Se désinscrire »', joined.label === 'Se désinscrire' && joined.kind === 'leave');
  check('le bouton reste actif', fresh.enabled && joined.enabled);
  // Le libellé interdit par la phase 2.2.
  check('« S\'inscrire » n\'apparaît nulle part',
    ![fresh.label, joined.label].some((label) => label.includes('inscrire') && !label.includes('désinscrire')));
  check('une billetterie est ignorée pour une sortie',
    decidePrimaryAction({ activityKind: 'OUTING', ticketTypes: [freeTicket] }).kind === 'participate');
});

scenario('Un événement dit « Obtenir un billet » ou « Réserver »', (check) => {
  const free = decidePrimaryAction({ activityKind: 'EVENT', ticketTypes: [freeTicket] });
  check('au moins une catégorie gratuite → « Obtenir un billet »',
    free.label === 'Obtenir un billet' && free.kind === 'free-ticket' && free.enabled);
  const mixed = decidePrimaryAction({ activityKind: 'EVENT', ticketTypes: [paidTicket, freeTicket] });
  check('une gratuite parmi des payantes → « Obtenir un billet »', mixed.kind === 'free-ticket');
  const paid = decidePrimaryAction({ activityKind: 'EVENT', ticketTypes: [paidTicket] });
  check('toutes payantes → « Réserver »', paid.label === 'Réserver' && paid.kind === 'reserve' && paid.enabled);
  check('jamais « Participer » pour un événement',
    ![free.label, mixed.label, paid.label].includes('Participer'));
});

scenario('Un événement ne promet rien qu\'il ne puisse tenir', (check) => {
  const loading = decidePrimaryAction({ activityKind: 'EVENT', ticketsLoading: true });
  check('pendant le chargement, le bouton est grisé', loading.enabled === false && loading.kind === 'tickets-loading');
  const failed = decidePrimaryAction({ activityKind: 'EVENT', ticketsError: true });
  check('un échec se dit, et ne propose pas de billet',
    failed.enabled === false && failed.label === 'Billetterie indisponible');
  const none = decidePrimaryAction({ activityKind: 'EVENT', ticketTypes: [] });
  check('aucune catégorie → bouton grisé', none.enabled === false && none.kind === 'no-tickets');
  const gone = decidePrimaryAction({ activityKind: 'EVENT', ticketTypes: [soldOut] });
  check('une catégorie épuisée ne compte pas', gone.kind === 'no-tickets' && gone.enabled === false);
  check('le chargement prime sur une liste vide',
    decidePrimaryAction({ activityKind: 'EVENT', ticketTypes: [], ticketsLoading: true }).kind === 'tickets-loading');
});

scenario('L\'écran n\'applique que la décision', (check) => {
  const screen = code('src/app/(events)/[id].tsx');
  // T2-C 5.3 : l'entrée est désormais un objet nommé, partagé avec
  // `isActivityClosed` — une seule description de l'activité, deux lectures.
  check('la décision vient de la fonction unique', /const primaryAction = decidePrimaryAction\(activityInput, language\);/.test(screen));
  check('et la fermeture se lit sur la même description', /const closed = isActivityClosed\(activityInput\);/.test(screen));
  check('plus aucun bouton ne lit `ticket_types`', !/event\.ticket_types/.test(screen));
  check('la même requête sert les mesures et le bouton',
    /const ticketingQuery = useEventTickets\(String\(id\)\);/.test(screen)
    && /const ticketing = ticketingQuery\.data;/.test(screen));
  check('le bouton porte le libellé décidé', /\{primaryAction\.label\}/.test(screen));
  check('et se grise quand la décision le dit', /!primaryAction\.enabled/.test(screen));
  // Décision de Daryl : un ÉVÉNEMENT n'a pas de groupe en V1. La requête n'est
  // plus émise pour un événement, et le bloc du groupe n'est plus rendu.
  check('le groupe n\'est interrogé que pour une sortie',
    /useOutingGroup\(event\?\.id \?\? id, activityKind === 'OUTING' && Boolean\(event\?\.is_participating\)\)/.test(screen));
  check('le bloc du groupe n\'est rendu que pour une sortie',
    /activityKind === 'OUTING' && event\.is_participating \?/.test(screen));
  check('le compte des inscriptions ne s\'affiche que pour une sortie',
    /\{activityKind === 'OUTING' \? \(\s*<View className="flex-row items-center gap-2 mb-5">/.test(screen));
});

scenario('Deux entrées distinctes dans l\'onglet Créer', (check) => {
  const choice = require('./_i18n_phrase').sourceFr(code('src/app/(create)/choice.tsx'));
  check('« Créer une sortie » existe', /title: 'Créer une sortie'/.test(choice));
  check('« Créer un événement » aussi', /title: 'Créer un événement'/.test(choice));
  check('la sortie annonce l\'absence de billetterie', /sans billetterie/.test(choice));
  check('l\'événement annonce la billetterie', /billets par catégorie/.test(choice));
  check('l\'événement exige un partenaire approuvé',
    /option\.id === 'partnerEvent'\) return canPublishEstablishment/.test(choice));
  check('les deux parcours sont distincts',
    /event: '\/\(create\)\/event', partnerEvent: '\/\(partner-dashboard\)\/events\/create'/.test(choice));
});

scenario('Le fil distingue la sortie de l\'événement', (check) => {
  check('la règle est écrite une fois', feedActionLabel('OUTING') === 'Accéder au groupe');
  check('et pour l\'événement', feedActionLabel('EVENT') === "Voir l'événement");

  /*
   * MISE A JOUR AP 2.3. La carte ne connaît pas l'appartenance, et le groupe se
   * refuse en 403 à un non-membre : elle annonce donc « Rejoindre la sortie »,
   * vers la page de la sortie, qui sait déjà afficher le bon état.
   */
  const outingCard = postReferenceCard({ referenceType: 'EVENT', referenceId: 'e1', activityKind: 'OUTING' });
  check('une publication de sortie mène à la sortie', outingCard.action === 'Rejoindre la sortie');
  const eventCard = postReferenceCard({ referenceType: 'EVENT', referenceId: 'e1', activityKind: 'EVENT' });
  check('une publication d\'événement mène à l\'événement', eventCard.action === 'Voir l’événement');
  const legacy = postReferenceCard({ referenceType: 'EVENT', referenceId: 'e1' });
  check('sans le type, le libellé d\'avant est conservé', legacy.action === 'Voir l’événement');

  // T2-C 7 : la valeur atteint désormais le fil, ce qui était la dette de 2.4.
  const feed = code('src/features/feed/feed.api.ts');
  check('le fil transporte le sous-type', /reference_subtype: item\.referenceSubtype \?\? null/.test(feed));
  const item = code('src/components/feed/VerticalFeedItem.tsx');
  check('la carte du fil le reçoit', /activityKind: post\.reference_subtype/.test(item));
  check('et la carte dépliée aussi', /activityKind=\{post\.reference_subtype\}/.test(item));
  const detail = code('src/app/(post)/[id].tsx');
  check('le détail d\'une publication aussi', /activityKind=\{post\.reference_subtype\}/.test(detail));
  check('les autres types ne bougent pas',
    postReferenceCard({ referenceType: 'PLACE', referenceId: 'p1' }).action === 'Voir le lieu');
});

scenario('Un événement ne propose ni participation ni groupe', (check) => {
  // Décision de Daryl : en V1, un ÉVÉNEMENT n'a pas de groupe de discussion, et
  // l'inscription n'existe pas pour lui — seule la billetterie.
  const forbidden = ['Participer', 'Se désinscrire', 'Accéder au groupe'];
  [
    { activityKind: 'EVENT', ticketTypes: [freeTicket] },
    { activityKind: 'EVENT', ticketTypes: [paidTicket] },
    { activityKind: 'EVENT', ticketTypes: [] },
    { activityKind: 'EVENT', ticketsLoading: true },
    { activityKind: 'EVENT', ticketsError: true },
    // Inscrit ou non, le résultat est le même : la participation n'existe pas.
    { activityKind: 'EVENT', isParticipating: true, ticketTypes: [freeTicket] },
    { activityKind: 'EVENT', isParticipating: true, ticketTypes: [] },
  ].forEach((input, index) => {
    const action = decidePrimaryAction(input);
    check(`cas ${index + 1} : ni participation ni groupe`, !forbidden.includes(action.label));
    check(`cas ${index + 1} : ni inscription`, !/inscrire/.test(action.label));
  });
  check('même inscrit, un événement garde son action de billetterie',
    decidePrimaryAction({ activityKind: 'EVENT', isParticipating: true, ticketTypes: [freeTicket] }).kind === 'free-ticket');

  // Une sortie, elle, ne change pas.
  check('une sortie garde « Participer »',
    decidePrimaryAction({ activityKind: 'OUTING', isParticipating: false }).label === 'Participer');
  check('et « Se désinscrire »',
    decidePrimaryAction({ activityKind: 'OUTING', isParticipating: true }).label === 'Se désinscrire');
});

scenario('Une activité terminée n\'accepte plus rien', (check) => {
  const past = '2026-12-11T15:17:00Z';
  const future = '2099-01-01T00:00:00Z';

  // Le serveur fait foi quand il a répondu.
  check('le serveur tranche', isActivityClosed({ closed: true, endsAt: future }) === true);
  check('et dans l\'autre sens aussi', isActivityClosed({ closed: false, endsAt: past }) === false);
  // Repli pour une réponse d'avant T2-C.
  check('sans le champ, la date de fin tranche', isActivityClosed({ endsAt: past }) === true);
  check('une fin à venir reste ouverte', isActivityClosed({ endsAt: future }) === false);
  check('sans date du tout, jamais terminée', isActivityClosed({}) === false);

  // Le libellé nomme le type de l'activité.
  const outing = decidePrimaryAction({ activityKind: 'OUTING', closed: true, isParticipating: true });
  check('une sortie dit « Sortie terminée »', outing.label === 'Sortie terminée' && outing.kind === 'closed');
  check('et son bouton est grisé', outing.enabled === false);
  const event = decidePrimaryAction({ activityKind: 'EVENT', closed: true, ticketTypes: [freeTicket] });
  check('un événement dit « Événement fermé »', event.label === 'Événement fermé' && event.kind === 'closed');
  check('même s\'il reste des places', event.enabled === false);

  // La fermeture prime sur tout le reste.
  check('elle prime sur la participation',
    decidePrimaryAction({ activityKind: 'OUTING', closed: true, isParticipating: false }).kind === 'closed');
  check('elle prime sur le chargement des billets',
    decidePrimaryAction({ activityKind: 'EVENT', closed: true, ticketsLoading: true }).kind === 'closed');

  const screen = code('src/app/(events)/[id].tsx');
  check('l\'écran dit depuis quand', phrase(screen, 'events.closedSince') && FR.events.closedSince.includes('depuis le {date}') && screen.includes('formatDate(event?.closed_at ?? event?.end_date'));
  check('à l\'heure de Douala', screen.includes("from '@/features/language/format'") && screen.includes("event?.end_date ?? '', language)"));
  /*
   * MISE A JOUR T2-D 2.1 : l'etat grise a DEMENAGE dans `PostActionButton`.
   *
   * L'ecran composait lui-meme `disabled` et `opacity` sur la ligne du bouton.
   * Il passe desormais `disabled={closed}` et `isLoading` au composant partage,
   * qui attenue a 0,55 sans faire disparaitre. La regle T2-C 5.3 ne change pas :
   * une fois la sortie terminee, le bouton reste VISIBLE et refuse l'appui.
   */
  check('le bouton du groupe reste visible mais grisé quand la sortie est terminée',
    /label=\{t\('events\.openGroup'\)\}[\s\S]{0,400}disabled=\{closed\}/.test(screen));
  check('et le chargement est distinct de la fermeture',
    /label=\{t\('events\.openGroup'\)\}[\s\S]{0,400}isLoading=\{resolveOutingGroup\.isPending\}/.test(screen));
  const button = code('src/components/ui/PostActionButton.tsx');
  check('le composant partagé atténue au lieu d\'effacer',
    button.includes('opacity: inactive ? 0.55 : 1'));
  check('et il refuse bien l\'appui', button.includes('disabled={inactive}'));
});

scenario('Les actions gardent la même décision en anglais', (check) => {
  for (const input of [{ activityKind: 'OUTING' }, { activityKind: 'OUTING', isParticipating: true },
    { activityKind: 'EVENT', closed: true }, { activityKind: 'EVENT', ticketsLoading: true }]) {
    const fr = decidePrimaryAction(input, 'fr');
    const en = decidePrimaryAction(input, 'en');
    check('même action et même accès', fr.kind === en.kind && fr.enabled === en.enabled);
    check('libellé traduit', en.label !== fr.label && !en.label.includes('.'));
  }
});

runAll();
