import { apiDelete, apiGet, apiPatch, apiPost, apiPut } from '@/services/api/client';
import type { FeeSchedule, TicketTypeInput, TicketTypeView } from './partner-events.types';
import { resolveTicketCategory } from '@/features/ticketing/ticket-category';

/** `TicketTypeEntity` tel que ticket-service le sérialise. */
interface BackendTicketType {
  id: string;
  code: string;
  name: string;
  description: string | null;
  price: number;
  quantityTotal: number;
  quantityReserved: number;
  quantitySold: number;
  salesStartAt: string | null;
  salesEndAt: string | null;
  status: string;
  /** T2-C 4.1 : absent d'une réponse d'avant T2-C. */
  category?: string | null;
}

interface BackendFeeSchedule {
  platformRate: number;
  providerRate: number;
  totalDeductedRate: number;
  minimumPaidPrice: number;
  buyerSurchargeRate: number;
  currency: string;
  /** CP 4.1. Facultatif : un serveur antérieur ne le porte pas. */
  paidTicketsEnabled?: boolean;
}

/** `status` vaut `ACTIVE` ou `INACTIVE` : l'entité n'a pas de booléen. */
function toTicketType(type: BackendTicketType): TicketTypeView {
  return {
    id: type.id,
    code: type.code,
    name: type.name,
    description: type.description,
    price: Number(type.price),
    quantityTotal: Number(type.quantityTotal ?? 0),
    quantitySold: Number(type.quantitySold ?? 0),
    salesStartAt: type.salesStartAt,
    salesEndAt: type.salesEndAt,
    active: type.status === 'ACTIVE',
    // Le serveur fait foi ; à défaut, la même règle de repli que la migration.
    category: resolveTicketCategory(type.category ?? type.code),
  };
}

/**
 * Les types de billets d'un événement, côté partenaire (`PartnerTicketController`).
 *
 * <p>La configuration de vente est créée par le serveur au premier type
 * (`TicketManagementService.configurationFor`) : le client n'a pas à l'ouvrir, et
 * n'invente ni la devise ni la période par défaut, qui vont de maintenant au début de
 * l'événement.</p>
 */
export const ticketTypesApi = {
  list: async (partnerId: string, eventId: string): Promise<TicketTypeView[]> =>
    (await apiGet<BackendTicketType[]>(`/partners/${partnerId}/tickets/events/${eventId}/types`))
      .map(toTicketType),

  create: async (partnerId: string, eventId: string, input: TicketTypeInput): Promise<TicketTypeView> =>
    toTicketType(await apiPost<BackendTicketType>(
      `/partners/${partnerId}/tickets/events/${eventId}/types`, input)),

  update: async (partnerId: string, typeId: string, input: TicketTypeInput): Promise<TicketTypeView> =>
    toTicketType(await apiPut<BackendTicketType>(`/partners/${partnerId}/tickets/types/${typeId}`, input)),

  /** Arrête ou reprend la vente, sans toucher aux billets déjà émis. */
  setActive: async (partnerId: string, typeId: string, active: boolean): Promise<TicketTypeView> =>
    toTicketType(await apiPatch<BackendTicketType>(
      `/partners/${partnerId}/tickets/types/${typeId}/active`, { active })),

  /** Refusé dès qu'un billet a été vendu : `TICKET_TYPE_HAS_SALES`. */
  remove: (partnerId: string, typeId: string) =>
    apiDelete<void>(`/partners/${partnerId}/tickets/types/${typeId}`),

  fees: async (): Promise<FeeSchedule> => {
    const fees = await apiGet<BackendFeeSchedule>('/tickets/fees');
    return {
      platformRate: Number(fees.platformRate),
      providerRate: Number(fees.providerRate),
      totalDeductedRate: Number(fees.totalDeductedRate),
      minimumPaidPrice: Number(fees.minimumPaidPrice),
      buyerSurchargeRate: Number(fees.buyerSurchargeRate ?? 0),
      currency: fees.currency ?? 'XAF',
      // CP 4.1. Absent vaut faux : aucun billet payant n'est proposé par défaut.
      paidTicketsEnabled: fees.paidTicketsEnabled === true,
    };
  },
};

/**
 * Le code d'un type, dérivé de son nom : majuscules, sans accents, tirets bas.
 *
 * <p>Le serveur exige un code non vide et unique dans l'événement ; le partenaire,
 * lui, ne doit pas avoir à en inventer un. Un suffixe numérique départage deux noms
 * qui donnent le même code.</p>
 */
export function ticketTypeCode(name: string, taken: readonly string[] = []): string {
  const base = name
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toUpperCase()
    .replace(/[^A-Z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, 24) || 'BILLET';
  if (!taken.includes(base)) return base;
  let suffix = 2;
  while (taken.includes(`${base}_${suffix}`)) suffix += 1;
  return `${base}_${suffix}`;
}
