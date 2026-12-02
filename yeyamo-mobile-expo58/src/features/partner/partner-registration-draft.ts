import { secureStore } from '@/services/storage/secure-store';
import { partnerApi, type CreatePartnerInput } from './partner.api';

const DRAFT_MAX_AGE_MS = 24 * 60 * 60 * 1000;

export interface PartnerRegistrationDraft {
  email: string;
  createdAt: number;
  input: CreatePartnerInput;
}

export async function savePartnerRegistrationDraft(input: CreatePartnerInput): Promise<void> {
  const draft: PartnerRegistrationDraft = {
    email: input.contactEmail.trim().toLowerCase(),
    createdAt: Date.now(),
    input,
  };
  await secureStore.set(secureStore.KEYS.PARTNER_REGISTRATION_DRAFT, JSON.stringify(draft));
}

export async function getPartnerRegistrationDraft(email: string): Promise<PartnerRegistrationDraft | null> {
  const raw = await secureStore.get(secureStore.KEYS.PARTNER_REGISTRATION_DRAFT);
  if (!raw) return null;
  try {
    const draft = JSON.parse(raw) as PartnerRegistrationDraft;
    const age = Date.now() - draft.createdAt;
    if (draft.email !== email.trim().toLowerCase()
        || !Number.isFinite(draft.createdAt)
        || age > DRAFT_MAX_AGE_MS) {
      if (age > DRAFT_MAX_AGE_MS) await clearPartnerRegistrationDraft();
      return null;
    }
    return draft;
  } catch {
    await clearPartnerRegistrationDraft();
    return null;
  }
}

export async function clearPartnerRegistrationDraft(): Promise<void> {
  await secureStore.remove(secureStore.KEYS.PARTNER_REGISTRATION_DRAFT);
}

export async function completePartnerRegistration(email: string): Promise<boolean> {
  const draft = await getPartnerRegistrationDraft(email);
  if (!draft) return false;
  try {
    await partnerApi.create(draft.input);
    await clearPartnerRegistrationDraft();
  } catch (requestError) {
    const code = typeof requestError === 'object' && requestError !== null && 'code' in requestError
      ? String((requestError as { code?: unknown }).code) : '';
    if (code !== 'PARTNER_ALREADY_EXISTS') throw requestError;
    await clearPartnerRegistrationDraft();
  }
  return true;
}
