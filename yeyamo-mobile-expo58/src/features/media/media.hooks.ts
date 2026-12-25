import { useMutation, useQuery } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { getMediaAttachment, uploadMedia, type MediaUploadAsset } from './media.api';

export function useUploadMedia() {
  const demo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useMutation({ mutationFn: ({ asset, options }: { asset: MediaUploadAsset; options?: Parameters<typeof uploadMedia>[1] }) => demo ? Promise.resolve({ id: `demo-media-${Date.now()}`, contentType: asset.mimeType ?? 'image/jpeg' }) : uploadMedia(asset, options) });
}

/**
 * Les metadonnees d'un media, par son identifiant (T2-D 4.2).
 *
 * <p>Existe pour la couverture d'un evenement, qui peut desormais etre une
 * VIDEO : la page doit savoir de quelle nature elle est, a quel ratio la poser,
 * et si sa vignette est prete -- trois choses que seule media-service sait.</p>
 *
 * <p>Gardee une heure : les dimensions et le type d'un media ne changent
 * jamais. Un seul essai : un media absent est une reponse, pas une panne.</p>
 */
export function useMediaAttachment(mediaId: string | null | undefined) {
  return useQuery({
    queryKey: ['media', 'attachment', String(mediaId ?? '')],
    enabled: Boolean(mediaId),
    queryFn: () => getMediaAttachment(String(mediaId)),
    staleTime: 60 * 60 * 1000,
    retry: false,
  });
}
