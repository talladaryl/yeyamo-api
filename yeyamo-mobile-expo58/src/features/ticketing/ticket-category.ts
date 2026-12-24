/**
 * Les catégories de billets, et leur étiquette (T2-C 4.1).
 *
 * <p>Cinq catégories fixes, du niveau d'entrée au plus élevé. L'ordre est celui
 * de la phase 4.1 et il gouverne l'affichage : une catégorie absente d'un
 * événement est simplement sautée.</p>
 *
 * <p>`ticket_types` ne portait aucune colonne de catégorie — `code` et `name`
 * étaient libres, et la production en contient un seul exemplaire,
 * `CONCERT_TIAKOLA`. La résolution ci-dessous accepte donc un code libre et
 * retombe sur `STANDARD`, ce que fait aussi la migration de la phase 4.3.</p>
 */
export const TICKET_CATEGORIES = ['STANDARD', 'CLASSIQUE', 'PREMIUM', 'VIP', 'VVIP'] as const;

export type TicketCategory = (typeof TICKET_CATEGORIES)[number];

const LABELS: Record<TicketCategory, string> = {
  STANDARD: 'Standard',
  CLASSIQUE: 'Classique',
  PREMIUM: 'Premium',
  VIP: 'VIP',
  VVIP: 'VVIP',
};

/**
 * Une couleur plate par catégorie, distincte et lisible en blanc.
 *
 * <p>Aucun dégradé, aucune transparence : ce sont des aplats, et le texte blanc
 * garde un contraste suffisant sur chacun.</p>
 */
const COLORS: Record<TicketCategory, string> = {
  STANDARD: '#475569',
  CLASSIQUE: '#0F766E',
  PREMIUM: '#B45309',
  VIP: '#7C3AED',
  VVIP: '#BE123C',
};

/** La catégorie d'un code libre ; `STANDARD` quand il n'en désigne aucune. */
export function resolveTicketCategory(code: string | null | undefined): TicketCategory {
  const normalized = (code ?? '').trim().toUpperCase();
  return (TICKET_CATEGORIES as readonly string[]).includes(normalized)
    ? (normalized as TicketCategory)
    : 'STANDARD';
}

/** « Standard », « VIP »… tel que l'écran doit l'écrire. */
export function ticketCategoryLabel(code: string | null | undefined): string {
  return LABELS[resolveTicketCategory(code)];
}

/** La couleur plate de l'étiquette. */
export function ticketCategoryColor(code: string | null | undefined): string {
  return COLORS[resolveTicketCategory(code)];
}

/** L'ordre d'affichage : du niveau d'entrée au plus élevé. */
export function ticketCategoryRank(code: string | null | undefined): number {
  return TICKET_CATEGORIES.indexOf(resolveTicketCategory(code));
}
