/**
 * C6c G4 — le menu d'un message, le délai de 60 secondes et les événements
 * temps réel.
 *
 * <p>Ce que ce harnais fixe : les options selon le rôle et l'état du message,
 * le fait que « Modifier » et « Supprimer pour tous » soient GRISÉES et non
 * masquées au-delà du délai, le calcul de ce délai avec l'horloge du SERVEUR —
 * y compris quand celle du téléphone est fausse — et l'application des nouveaux
 * événements WebSocket sans rechargement.</p>
 *
 * <p>Tourne contre le VRAI `features/chat/message-actions.ts` et le VRAI
 * `features/chat/chat.store.ts`.</p>
 *
 * Execution :  node scripts/tests/_test_message_actions.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner } = require('./_test_bootstrap');

const {
  messageActions,
  messageActionWindow,
  estimateServerClockOffsetMs,
  MESSAGE_ACTION_WINDOW_SECONDS,
  WINDOW_EXPIRED_MESSAGE,
} = require(PROJECT_ROOT + '/src/features/chat/message-actions.ts');
const { useChatStore } = require(PROJECT_ROOT + '/src/features/chat/chat.store.ts');

const { scenario, runAll } = createRunner();

const keys = (state) => messageActions(state).map((action) => action.key).join(',');
const option = (state, key) => messageActions(state).find((action) => action.key === key);

const OWN_FRESH = { isOwn: true, hasText: true, isDeleted: false, canPin: true, isPinned: false, expired: false };

scenario('Son propre message, dans le délai : tout est proposé', (check) => {
  check('ordre exact',
    keys(OWN_FRESH) === 'copy,forward,pin,edit,delete-for-me,delete-for-all', keys(OWN_FRESH));
  check('modifier est actif', !option(OWN_FRESH, 'edit').disabled);
  check('supprimer pour tous est actif', !option(OWN_FRESH, 'delete-for-all').disabled);
  check('les deux suppressions sont en rouge',
    option(OWN_FRESH, 'delete-for-me').tone === 'destructive'
      && option(OWN_FRESH, 'delete-for-all').tone === 'destructive');
});

scenario('Au-delà de 60 secondes : grisées, jamais masquées', (check) => {
  const expired = { ...OWN_FRESH, expired: true };
  check('les six options sont toujours là',
    keys(expired) === 'copy,forward,pin,edit,delete-for-me,delete-for-all', keys(expired));
  check('modifier est grisée', option(expired, 'edit').disabled === true);
  check('supprimer pour tous est grisée', option(expired, 'delete-for-all').disabled === true);
  // Ce qui ne depend pas du delai ne bouge pas.
  check('copier reste actif', !option(expired, 'copy').disabled);
  check('supprimer pour moi reste actif', !option(expired, 'delete-for-me').disabled);
  check('la phrase du refus est celle du cahier des charges',
    WINDOW_EXPIRED_MESSAGE === 'Le délai de 60 secondes est dépassé.', WINDOW_EXPIRED_MESSAGE);
});

scenario('Le message d\'un autre : ni modifier, ni supprimer pour tous', (check) => {
  const other = { ...OWN_FRESH, isOwn: false };
  check('ces deux options sont absentes, pas grisées',
    keys(other) === 'copy,forward,pin,delete-for-me', keys(other));
  // « Supprimer pour moi » reste : elle ne retire rien aux autres.
  check('supprimer pour moi est là', Boolean(option(other, 'delete-for-me')));
});

scenario('Épingler suit le droit, et dit l\'état', (check) => {
  check('sans droit, pas d\'option',
    keys({ ...OWN_FRESH, canPin: false }).indexOf('pin') === -1, keys({ ...OWN_FRESH, canPin: false }));
  check('non épinglé', option(OWN_FRESH, 'pin').label === 'Épingler', option(OWN_FRESH, 'pin').label);
  check('déjà épinglé',
    option({ ...OWN_FRESH, isPinned: true }, 'pin').label === 'Désépingler',
    option({ ...OWN_FRESH, isPinned: true }, 'pin').label);
});

scenario('Un message supprimé pour tous ne laisse que « Supprimer pour moi »', (check) => {
  const deleted = { ...OWN_FRESH, isDeleted: true };
  check('une seule option', keys(deleted) === 'delete-for-me', keys(deleted));
});

scenario('Un message sans texte n\'offre pas « Copier »', (check) => {
  const media = { ...OWN_FRESH, hasText: false };
  check('pas de copie', keys(media).indexOf('copy') === -1, keys(media));
  check('mais le transfert reste', keys(media).indexOf('forward') === 0, keys(media));
  // Modifier porte sur un TEXTE : rien a corriger sur une piece jointe seule.
  check('pas de modification', keys(media).indexOf('edit') === -1, keys(media));
});

scenario('Le délai est mesuré avec l\'horloge du serveur', (check) => {
  const sentAt = '2026-12-16T10:00:00.000Z';
  const sentMs = Date.parse(sentAt);

  check('à 59 secondes, il reste du temps',
    messageActionWindow({ sentAt, nowMs: sentMs + 59_000 }).expired === false);
  check('à 61 secondes, c\'est passé',
    messageActionWindow({ sentAt, nowMs: sentMs + 61_000 }).expired === true);
  check('la fenêtre est bien de 60 secondes', MESSAGE_ACTION_WINDOW_SECONDS === 60);
  check('le reste est borné à zéro, jamais négatif',
    messageActionWindow({ sentAt, nowMs: sentMs + 300_000 }).remainingMs === 0);
  check('une date illisible est traitée comme passée',
    messageActionWindow({ sentAt: 'hier' }).expired === true);
  check('une date absente aussi', messageActionWindow({ sentAt: null }).expired === true);
});

scenario('Une horloge de téléphone fausse ne décide de rien', (check) => {
  const sentAt = '2026-12-16T10:00:00.000Z';
  const sentMs = Date.parse(sentAt);

  // Telephone en AVANCE de deux minutes : sans correction, « Modifier » serait
  // grisee des l'envoi.
  const ahead = estimateServerClockOffsetMs(sentAt, sentMs + 120_000);
  check('décalage estimé à +2 minutes', ahead === 120_000, String(ahead));
  check('le message reste modifiable juste après l\'envoi',
    messageActionWindow({ sentAt, nowMs: sentMs + 120_000 + 5_000, offsetMs: ahead }).expired === false);

  // Telephone en RETARD de deux minutes : sans correction, il laisserait tenter
  // un geste que le serveur refuse.
  const behind = estimateServerClockOffsetMs(sentAt, sentMs - 120_000);
  check('décalage estimé à -2 minutes', behind === -120_000, String(behind));
  check('un message vieux de 90 s est bien refusé',
    messageActionWindow({ sentAt, nowMs: sentMs - 120_000 + 90_000, offsetMs: behind }).expired === true);

  check('sans date de référence, aucune correction', estimateServerClockOffsetMs(null) === 0);
  check('une date illisible non plus', estimateServerClockOffsetMs('pas une date') === 0);
});

scenario('Les nouveaux événements s\'appliquent sans recharger', (check) => {
  const conversationId = 'conversation-7';
  const store = () => useChatStore.getState();
  store().reset();
  store().appendMessage(conversationId, {
    id: 'm-1', conversation_id: conversationId, sender: { id: 'u-1', username: 'u', display_name: 'U', avatar_url: null, is_verified: false },
    body: 'Première version', message_type: 'text', type: 'text', media_url: null, attachments: [],
    reply_to: null, read_at: null, created_at: '2026-12-16T10:00:00.000Z',
  });

  store().applyMessagePatch(conversationId, 'm-1', { body: 'Corrigée', edited_at: '2026-12-16T10:00:30.000Z' });
  let message = store().messages[conversationId][0];
  check('la correction est appliquée', message.body === 'Corrigée', message.body);
  check('la mention « modifié » est posée', Boolean(message.edited_at));

  store().applyMessagePatch(conversationId, 'm-1', { pinned_at: '2026-12-16T10:01:00.000Z' });
  check('l\'épingle est appliquée', Boolean(store().messages[conversationId][0].pinned_at));

  store().applyMessagePatch(conversationId, 'm-1', { pinned_at: null });
  check('et retirée', store().messages[conversationId][0].pinned_at === null);

  store().applyMessagePatch(conversationId, 'm-1', { body: 'Ce message a été supprimé', deleted: true, attachments: [] });
  message = store().messages[conversationId][0];
  check('la suppression pour tous remplace le contenu', message.body === 'Ce message a été supprimé', message.body);
  check('et le marque supprimé', message.deleted === true);

  // Un message inconnu du tampon n'est pas invente.
  store().applyMessagePatch(conversationId, 'inconnu', { body: 'Fantôme' });
  check('aucun message fantôme', store().messages[conversationId].length === 1,
    String(store().messages[conversationId].length));
  store().reset();
});

runAll();
