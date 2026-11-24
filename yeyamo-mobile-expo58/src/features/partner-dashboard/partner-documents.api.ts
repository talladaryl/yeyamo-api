import { apiDelete, apiGet, apiPost } from '@/services/api/client';

/** Type de pièce accepté pour la pièce d'identité du responsable. */
export type IdentityDocumentKind = 'NATIONAL_ID_CARD' | 'PASSPORT';
/** Face photographiée. Le passeport n'a qu'une page d'identité, envoyée comme `FRONT`. */
export type DocumentSide = 'FRONT' | 'BACK';

export interface PartnerDocument {
  id: string;
  type: string;
  identityKind: IdentityDocumentKind | null;
  side: DocumentSide | null;
  status: string;
  uploadedAt: string;
  sizeBytes: number;
  contentType: string;
}

export interface AcceptedKind {
  kind: IdentityDocumentKind;
  sides: DocumentSide[];
}

export interface KycRequirementRule {
  documentType: string;
  required: boolean;
  description: string | null;
  acceptedKinds: AcceptedKind[];
}

export interface KycRequirements {
  countryCode: string;
  partnerType: string;
  rules: KycRequirementRule[];
}

export interface UploadIdentityPhotoInput {
  uri: string;
  contentType: 'image/jpeg' | 'image/png';
  identityKind: IdentityDocumentKind;
  side: DocumentSide;
  onProgress?: (ratio: number) => void;
}

/** Le nom transmis est généré : il ne doit jamais porter celui du fichier de l'appareil. */
function generatedName(contentType: string): string {
  return contentType === 'image/png' ? 'piece.png' : 'piece.jpg';
}

export const partnerDocumentsApi = {
  list: () => apiGet<PartnerDocument[]>('/partners/me/documents'),

  requirements: (countryCode: string, partnerType: string) =>
    apiGet<KycRequirements>(
      `/partners/onboarding/requirements?countryCode=${encodeURIComponent(countryCode)}&partnerType=${encodeURIComponent(partnerType)}`,
    ),

  upload: ({ uri, contentType, identityKind, side, onProgress }: UploadIdentityPhotoInput) => {
    const form = new FormData();
    // React Native attache lui-même la frontière multipart : ne pas fixer de Content-Type ici.
    form.append('file', { uri, name: generatedName(contentType), type: contentType } as unknown as Blob);
    return apiPost<PartnerDocument>(
      `/partners/me/documents?type=OWNER_IDENTITY&identityKind=${identityKind}&side=${side}`,
      form,
      {
        timeout: 60_000,
        onUploadProgress: (event) => {
          if (!onProgress) return;
          const total = event.total ?? 0;
          onProgress(total > 0 ? Math.min(1, event.loaded / total) : 0);
        },
      },
    );
  },

  remove: (documentId: string) => apiDelete<void>(`/partners/me/documents/${documentId}`),
};

/** Les faces attendues pour un type de pièce, d'après ce que le serveur annonce. */
export function expectedSides(
  requirements: KycRequirements | undefined,
  kind: IdentityDocumentKind,
): DocumentSide[] {
  const rule = requirements?.rules.find((item) => item.documentType === 'OWNER_IDENTITY');
  const accepted = rule?.acceptedKinds.find((item) => item.kind === kind);
  if (accepted?.sides.length) return accepted.sides;
  return kind === 'NATIONAL_ID_CARD' ? ['FRONT', 'BACK'] : ['FRONT'];
}

/** Le type de pièce déjà choisi dans le dossier, s'il y en a un. */
export function currentKind(documents: PartnerDocument[]): IdentityDocumentKind | null {
  const identity = documents.find((item) => item.type === 'OWNER_IDENTITY' && item.identityKind);
  return identity?.identityKind ?? null;
}
