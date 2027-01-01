import { translateIn } from '@/features/language/translate';
import type { AppLanguage } from '@/features/language/language.mapping';
import type { PublicEventTickets, TicketSalesState } from './types';

/**
 * Ce que l'écran dit de la billetterie d'un événement (H2 1.2).
 *
 * <p><strong>Ce qui était faux.</strong> La page d'un événement et l'écran des
 * billets affichaient « Aucun billet disponible » dès que la liste revenait
 * vide. Or elle revient vide dans quatre situations très différentes, et l'une
 * d'elles est un billet gratuit avec cinq cents places libres dont la fenêtre de
 * vente est fermée. Le partenaire lisait donc « aucun billet » pour une
 * billetterie pleine.</p>
 *
 * <p><strong>La règle vit ici, et nulle part ailleurs.</strong> Le serveur
 * tranche l'état ; cette fonction se contente de choisir le mot et l'icône.
 * Les deux écrans la lisent, donc ils ne peuvent pas diverger.</p>
 */

export interface TicketingNotice {
  /** `ON_SALE` : il y a des billets à afficher, aucun message à mettre à leur place. */
  state: TicketSalesState;
  /** Le titre affiché, ou `null` quand la vente est ouverte. */
  title: string | null;
  /** Une phrase d'explication, ou `null`. */
  message: string | null;
  /** Nom d'icône Feather, ou `null`. */
  icon: string | null;
  /** Vrai quand l'action d'achat doit être masquée ou désactivée. */
  purchaseBlocked: boolean;
}

const NOTICES: Record<Exclude<TicketSalesState, 'ON_SALE'>, { title: string; message: string; icon: string }> = {
  SOLD_OUT: {
    title: 'tickets.soldOut',
    message: 'tickets.soldOutBody',
    icon: 'slash',
  },
  SALES_CLOSED: {
    title: 'tickets.salesClosed',
    message: 'tickets.salesClosedBody',
    icon: 'clock',
  },
  SALES_NOT_OPEN: {
    title: 'tickets.notOpen',
    message: 'tickets.notOpenBody',
    icon: 'calendar',
  },
  NO_TICKETS: {
    title: 'tickets.none',
    message: 'tickets.noneBody',
    icon: 'info',
  },
};

/**
 * L'état à afficher pour cette billetterie.
 *
 * <p>Pure : aucune requête, aucune date lue sur le téléphone. Quand le serveur
 * ne rend pas encore `salesState` — une réponse d'avant H2 1.2 —, on retombe sur
 * ce que l'on sait : des billets à afficher, ou rien. C'est exactement
 * l'ancien comportement, et jamais un message inventé.</p>
 */
export function ticketingNotice(tickets: PublicEventTickets | null | undefined, language: AppLanguage = 'fr'): TicketingNotice {
  const hasTickets = (tickets?.tickets?.length ?? 0) > 0;
  const state = tickets?.salesState ?? (hasTickets ? 'ON_SALE' : 'NO_TICKETS');

  if (state === 'ON_SALE' || hasTickets) {
    // Des billets sont là : ils parlent d'eux-mêmes, aucun message par-dessus.
    return { state: 'ON_SALE', title: null, message: null, icon: null, purchaseBlocked: false };
  }

  const notice = NOTICES[state];
  return {
    state,
    title: translateIn(language, notice.title),
    message: translateIn(language, notice.message),
    icon: notice.icon,
    purchaseBlocked: true,
  };
}
