import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { partnerApi } from './partner.api';
import {
  currentKind,
  partnerDocumentsApi,
  type DocumentSide,
  type IdentityDocumentKind,
  type PartnerDocument,
} from './partner-documents.api';
import { discard, type PreparedPhoto } from './identity-photo';

const DOSSIER_KEY = ['partner', 'backend', 'dossier'] as const;

export function usePartnerDocuments(enabled = true) {
  return useQuery({
    queryKey: [...DOSSIER_KEY, 'documents'],
    queryFn: partnerDocumentsApi.list,
    enabled,
    staleTime: 0,
  });
}

export function useKycRequirements(countryCode: string | null | undefined, partnerType: string | undefined) {
  return useQuery({
    queryKey: [...DOSSIER_KEY, 'requirements', countryCode, partnerType],
    queryFn: () => partnerDocumentsApi.requirements(countryCode!, partnerType!),
    enabled: Boolean(countryCode && partnerType),
    staleTime: 10 * 60 * 1000,
  });
}

function isNetworkError(error: unknown): boolean {
  if (typeof error !== 'object' || error === null) return false;
  const value = error as { status?: number; code?: string };
  return value.status === undefined || value.status === 0 || value.code === 'NETWORK_ERROR';
}

/**
 * L'envoi part dès que la photo est choisie : si l'application se ferme, le dossier
 * se reprend là où il en était. Une coupure réseau est retentée une fois, sans que
 * le partenaire ait à reprendre la photo.
 */
export function useUploadIdentityPhoto() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: async (input: {
      photo: PreparedPhoto;
      identityKind: IdentityDocumentKind;
      side: DocumentSide;
      onProgress?: (ratio: number) => void;
    }) => {
      const send = () => partnerDocumentsApi.upload({
        uri: input.photo.uri,
        contentType: input.photo.contentType,
        identityKind: input.identityKind,
        side: input.side,
        onProgress: input.onProgress,
      });
      let document: PartnerDocument;
      try {
        document = await send();
      } catch (error) {
        if (!isNetworkError(error)) throw error;
        document = await send();
      }
      // Le fichier temporaire n'a plus de raison de rester sur l'appareil.
      discard(input.photo.uri);
      return document;
    },
    onSuccess: () => void client.invalidateQueries({ queryKey: [...DOSSIER_KEY, 'documents'] }),
  });
}

export function useRemoveIdentityPhoto() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (documentId: string) => partnerDocumentsApi.remove(documentId),
    onSuccess: () => void client.invalidateQueries({ queryKey: [...DOSSIER_KEY, 'documents'] }),
  });
}

export function useSubmitDossier() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: partnerApi.submit,
    onSuccess: () => void client.invalidateQueries({ queryKey: ['partner'] }),
  });
}

/** La pièce déposée pour cette face, s'il y en a une. */
export function documentFor(
  documents: PartnerDocument[] | undefined,
  kind: IdentityDocumentKind,
  side: DocumentSide,
): PartnerDocument | undefined {
  return documents?.find(
    (item) => item.type === 'OWNER_IDENTITY' && item.identityKind === kind && item.side === side,
  );
}

export { currentKind };
