import { apiGet } from '@/services/api/client';
import { randomUuid } from '@/utils/id';

/**
 * Recherche d'adresse (C5 K3).
 *
 * <p>La clé du fournisseur reste sur le serveur : l'application n'appelle que
 * `/geo/**`, qui relaie la requête. Une recherche = une session, comme le
 * fournisseur le facture : le jeton est créé une fois, envoyé sur chaque
 * frappe, puis sur la résolution du lieu choisi, qui clôt la session.</p>
 */

export interface AddressSuggestion {
  placeId: string;
  /** Le libellé complet, tel qu'il est affiché dans la liste. */
  description: string;
  mainText: string;
  secondaryText: string;
}

export interface ResolvedAddress {
  placeId: string | null;
  formattedAddress: string;
  displayName: string;
  latitude: number;
  longitude: number;
}

/** Le minimum en dessous duquel une requête ne vaut pas un appel facturé. */
export const MIN_ADDRESS_QUERY_LENGTH = 3;

export function createAddressSessionToken(): string {
  return randomUuid();
}

function text(value: unknown): string {
  return typeof value === 'string' ? value : '';
}

function suggestion(raw: unknown): AddressSuggestion | null {
  if (!raw || typeof raw !== 'object') return null;
  const record = raw as Record<string, unknown>;
  const placeId = text(record.placeId);
  if (!placeId) return null;
  const description = text(record.description);
  const mainText = text(record.mainText) || description;
  return {
    placeId,
    description: description || mainText,
    mainText,
    secondaryText: text(record.secondaryText),
  };
}

function resolved(raw: unknown): ResolvedAddress | null {
  if (!raw || typeof raw !== 'object') return null;
  const record = raw as Record<string, unknown>;
  const latitude = Number(record.latitude);
  const longitude = Number(record.longitude);
  if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) return null;
  const formattedAddress = text(record.formattedAddress);
  const displayName = text(record.displayName) || formattedAddress;
  return {
    placeId: text(record.placeId) || null,
    formattedAddress: formattedAddress || displayName,
    displayName,
    latitude,
    longitude,
  };
}

/** Les suggestions pour une saisie. Rien n'est envoyé en dessous de trois caractères. */
export async function searchAddresses(
  input: string,
  sessionToken: string,
  position?: { latitude: number; longitude: number } | null,
): Promise<AddressSuggestion[]> {
  const trimmed = input.trim();
  if (trimmed.length < MIN_ADDRESS_QUERY_LENGTH) return [];
  const params: Record<string, string | number> = { input: trimmed, sessionToken };
  if (position && Number.isFinite(position.latitude) && Number.isFinite(position.longitude)) {
    params.latitude = position.latitude;
    params.longitude = position.longitude;
  }
  const response = await apiGet<unknown>('/geo/autocomplete', { params });
  return (Array.isArray(response) ? response : [])
    .map(suggestion)
    .filter((item): item is AddressSuggestion => item !== null);
}

/** Résout le lieu choisi. Cet appel clôt la session de facturation. */
export async function resolveAddress(placeId: string, sessionToken?: string): Promise<ResolvedAddress> {
  const response = await apiGet<unknown>(`/geo/place/${encodeURIComponent(placeId)}`, {
    params: sessionToken ? { sessionToken } : undefined,
  });
  const address = resolved(response);
  if (!address) throw new Error('ADDRESS_WITHOUT_POSITION');
  return address;
}

/** L'adresse d'une position : « Ma position actuelle ». */
export async function describePosition(latitude: number, longitude: number): Promise<ResolvedAddress> {
  const response = await apiGet<unknown>('/geo/reverse', { params: { latitude, longitude } });
  const address = resolved(response);
  if (!address) throw new Error('ADDRESS_WITHOUT_POSITION');
  return address;
}
