import { translateIn } from '@/features/language/translate';
import type { AppLanguage } from '@/features/language/language.mapping';
/**
 * Le bouton principal d'une activité : un seul endroit qui décide (T2-C 2.2).
 *
 * <p><strong>Le défaut corrigé.</strong> L'écran lisait DÉJÀ la vraie
 * billetterie — `useEventTickets` sur la route publique, drapeau
 * `ticketing_enabled` vrai par défaut — mais seulement pour afficher des
 * MESURES : « À partir de », « Types », « Places restantes ». Le BOUTON, lui,
 * était décidé sur `event.ticket_types`, un champ que l'API réelle ne renseigne
 * jamais, son unique producteur étant `mockData.ts:68`. La branche billetterie
 * et ses boutons ne s'affichaient donc jamais en session réelle, et toute
 * activité — sortie comme événement — montrait « Participer » /
 * « Se désinscrire ». C'est exactement C2 : la donnée était là, rien ne la
 * transformait en action.</p>
 *
 * <p>La décision vit maintenant ici, dans une fonction pure, testée pour chaque
 * cas. L'écran ne fait que l'afficher.</p>
 */

/** Ce que le serveur dit de l'activité (`EventResponse.activityKind`, T2-C 2.3). */
export type ActivityKind = 'OUTING' | 'EVENT';

/**
 * Un type de billet, tel que `PublicTicketType` le porte déjà.
 *
 * <p>La forme est reprise de `features/ticketing/types.ts` plutôt que
 * redéclarée : l'écran lit la billetterie par `useEventTickets`, et dupliquer
 * l'appel ou le type créerait deux sources pour une seule vérité. `available`
 * est posé par le mapping à partir de `quantityAvailable > 0` ; le serveur a
 * déjà filtré statut et fenêtre de vente dans `availableTypes`.</p>
 */
export type AvailableTicketType = {
  id: string;
  name: string;
  price: number;
  remaining: number;
  available: boolean;
};

export type PrimaryActionKind =
  | 'participate'
  | 'leave'
  | 'free-ticket'
  | 'reserve'
  | 'tickets-loading'
  | 'tickets-unavailable'
  | 'no-tickets'
  | 'closed';

export type PrimaryAction = {
  kind: PrimaryActionKind;
  label: string;
  /** Faux quand le bouton doit être grisé : rien à faire, ou rien de disponible. */
  enabled: boolean;
};

export type ActivityActionInput = {
  /** Le champ du serveur ; absent sur une réponse d'avant T2-C. */
  activityKind?: ActivityKind | null;
  /** Le repli quand `activityKind` est absent : la MÊME règle que le serveur. */
  organizerType?: 'EXPLORER' | 'PARTNER' | null;
  isParticipating?: boolean | null;
  ticketTypes?: AvailableTicketType[] | null;
  ticketsLoading?: boolean;
  ticketsError?: boolean;
  /**
   * L'activité est terminée, dit par le serveur (T2-C 5.1).
   *
   * <p>Le serveur fait foi : `Event.isClosed()` est la seule écriture de la
   * règle, et il refuse de toute façon en 409 `EVENT_CLOSED`. Quand le champ est
   * absent — une réponse d'avant T2-C — on retombe sur `endsAt`, par la même
   * comparaison : la date de fin est-elle passée.</p>
   */
  closed?: boolean | null;
  closedAt?: string | null;
  /** La date de fin, pour le repli quand `closed` est absent. */
  endsAt?: string | null;
};

/**
 * L'activité est-elle terminée ? Une seule lecture, côté application (T2-C 5.1).
 *
 * <p>Jamais une règle concurrente de celle du serveur : s'il a répondu, c'est lui
 * qui tranche. Le repli existe pour qu'une réponse d'avant T2-C ne fasse pas
 * passer une activité finie pour ouverte.</p>
 */
export function isActivityClosed(input: ActivityActionInput): boolean {
  if (typeof input.closed === 'boolean') return input.closed;
  if (!input.endsAt) return false;
  const endsAt = new Date(input.endsAt).getTime();
  return Number.isFinite(endsAt) && endsAt < Date.now();
}

/**
 * Sortie ou événement, sans jamais rendre `undefined`.
 *
 * <p>Le repli reprend la règle écrite côté serveur dans `ActivityKind.of` :
 * organisateur partenaire → événement, tout le reste → sortie. Une activité
 * créée avant T2-C est donc classée de façon identique des deux côtés.</p>
 */
export function resolveActivityKind(input: ActivityActionInput): ActivityKind {
  if (input.activityKind === 'OUTING' || input.activityKind === 'EVENT') return input.activityKind;
  return input.organizerType === 'PARTNER' ? 'EVENT' : 'OUTING';
}

/** Un billet est proposable quand il en reste. */
function isObtainable(type: AvailableTicketType): boolean {
  return type.available && type.remaining > 0;
}

/**
 * Le bouton principal, et lui seul.
 *
 * <p>Jamais « S'inscrire » : une sortie dit « Participer », un événement dit
 * « Obtenir un billet » quand au moins une catégorie gratuite est disponible, et
 * « Réserver » quand toutes les catégories disponibles sont payantes.</p>
 */
export function decidePrimaryAction(input: ActivityActionInput, language: AppLanguage = 'fr'): PrimaryAction {
  /*
   * T2-C 5.3. Une activité terminée n'accepte plus rien : ni participation, ni
   * billet. Le libellé nomme le type — « Sortie terminée » / « Événement fermé »
   * — et la date est ajoutée par l'écran, qui seul connaît le fuseau de Douala.
   *
   * Ce test vient EN PREMIER : avant le type, avant la billetterie. Une sortie
   * finie ne doit pas dire « Participer », et un événement fini ne doit pas dire
   * « Obtenir un billet » même s'il reste des places.
   */
  if (isActivityClosed(input)) {
    return {
      kind: 'closed',
      label: resolveActivityKind(input) === 'OUTING' ? translateIn(language, 'events.outingClosed') : translateIn(language, 'events.eventClosed'),
      enabled: false,
    };
  }

  if (resolveActivityKind(input) === 'OUTING') {
    return input.isParticipating
      ? { kind: 'leave', label: translateIn(language, 'events.leave'), enabled: true }
      : { kind: 'participate', label: translateIn(language, 'events.participate'), enabled: true };
  }

  // Un événement, donc une billetterie. Tant qu'on ne sait pas ce qu'elle
  // contient, on ne propose rien : promettre un billet qui n'existe pas est
  // exactement le défaut que cette fonction ferme.
  if (input.ticketsLoading) {
    return { kind: 'tickets-loading', label: translateIn(language, 'tickets.loading'), enabled: false };
  }
  if (input.ticketsError) {
    return { kind: 'tickets-unavailable', label: translateIn(language, 'tickets.salesUnavailable'), enabled: false };
  }

  const available = (input.ticketTypes ?? []).filter(isObtainable);
  if (available.length === 0) {
    return { kind: 'no-tickets', label: translateIn(language, 'tickets.noAvailable'), enabled: false };
  }
  return available.some((type) => type.price === 0)
    ? { kind: 'free-ticket', label: translateIn(language, 'tickets.getTicket'), enabled: true }
    : { kind: 'reserve', label: translateIn(language, 'events.book'), enabled: true };
}

/**
 * Le libellé que porte une publication d'activité dans le fil (T2-C 2.4).
 *
 * <p>Une sortie mène à son groupe, un événement à sa page de billetterie. Le
 * fil portait « Voir l'événement » dans les deux cas.</p>
 */
export function feedActionLabel(kind: ActivityKind, language: AppLanguage = 'fr'): string {
  return kind === 'OUTING' ? translateIn(language, 'events.openGroup') : translateIn(language, 'events.viewEvent');
}

/**
 * Ce que porte une publication d'activité, à partir de son SOUS-TYPE BRUT (D3).
 *
 * <p><strong>Décision de Daryl (3b, D3), qui remplace la mienne.</strong> En
 * phase 2 j'avais décidé qu'un sous-type absent valait « sortie » : avant T2-C,
 * une référence {@code EVENT} ne pouvait être qu'une sortie, donc une publication
 * ancienne gardait son libellé. La production a montré le coût de ce choix : la
 * publication de « Concert Daryl » — un ÉVÉNEMENT — porte
 * {@code reference_subtype = NULL} dans la projection du fil, et affichait donc
 * « Accéder au groupe » vers un groupe qui n'existe pas (un événement n'en a pas
 * en V1).</p>
 *
 * <p><strong>La règle est donc inversée, et elle est plus sûre.</strong> Seul un
 * {@code OUTING} EXPLICITE mène au groupe. Tout le reste — {@code EVENT}, une
 * valeur inconnue, {@code null} — mène à la page de l'activité, qui sait déjà
 * afficher le groupe d'une sortie. Le pire cas devient « un clic de plus pour
 * rejoindre un groupe » au lieu de « un bouton qui ne mène nulle part ».</p>
 *
 * <p><strong>Une seule fonction, trois surfaces.</strong> Le fil, le détail d'une
 * publication et le profil la lisent : ils ne peuvent plus diverger. C'est
 * exactement ce qui s'était produit — {@code post-reference.ts} appliquait déjà
 * cette règle, le fil non.</p>
 */
export function activityActionFor(
  referenceSubtype: string | null | undefined,
  isParticipating?: boolean | null,
  language: AppLanguage = 'fr',
): {
  kind: ActivityKind;
  label: string;
  /** Vrai quand l'action rejoint une conversation, et non une page. */
  opensGroup: boolean;
} {
  const explicitOuting = typeof referenceSubtype === 'string'
    && referenceSubtype.trim().toUpperCase() === 'OUTING';
  if (!explicitOuting) {
    return { kind: 'EVENT', label: feedActionLabel('EVENT', language), opensGroup: false };
  }
  /*
   * AP 2.3. Le groupe ne s'ouvre QUE pour un membre confirmé.
   *
   * <p><strong>Le défaut corrigé.</strong> Le fil affichait « Accéder au groupe »
   * sur TOUTE publication de sortie, sans aucun contrôle d'appartenance — alors
   * que la page de l'événement, elle, le conditionne depuis T2-C à
   * `event.is_participating`. Un non-membre appuyait donc dessus et recevait
   * `403 "User is not an active conversation member"` de messaging-service :
   * c'est le refus observé sur la sortie 685c627f.</p>
   *
   * <p><strong>Pourquoi un non-membre va à la PAGE et non au groupe.</strong> La
   * projection du fil ne porte pas l'appartenance : elle n'a ni colonne ni
   * événement pour cela. Plutôt que de l'inventer, l'action le reconnaît — un
   * `isParticipating` absent vaut « on ne sait pas », donc « rejoindre », et la
   * page de la sortie sait déjà afficher le bon état : rejoindre, complet, ou
   * terminée. C'est la même arbitrage que la décision D3 : un clic de plus pour
   * un membre vaut mieux qu'un bouton qui ne mène nulle part.</p>
   */
  return isParticipating === true
    ? { kind: 'OUTING', label: feedActionLabel('OUTING', language), opensGroup: true }
    : { kind: 'OUTING', label: translateIn(language, 'events.joinOuting'), opensGroup: false };
}
