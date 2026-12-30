import { apiPost, apiDelete, apiGet, apiPatch, apiPut } from '@/services/api/client';
import { absoluteApiUrl } from '@/services/api/contracts';
import type { EntityId } from '@/types/api.types';
import type { CreatePostPayload, UploadedMedia } from './types';
import { traceMediaRuntime } from '@/features/media/media.runtime-trace';
import { uploadMediaFormData } from '@/features/media/media.api';

interface BackendMedia {
  id: string;
  type: 'IMAGE' | 'VIDEO';
  contentUrl: string;
}

interface BackendPost {
  id: string;
}

/**
 * Ce que content-service dit d'une publication dont on est l'auteur (C6c P1).
 *
 * <p>Seuls les champs dont le menu « ⋯ » a besoin sont déclarés. Les deux
 * booléens sont des AJOUTS de la phase 1 : sur un serveur plus ancien ils
 * arrivent `undefined`, et l'appelant doit le traiter comme « inconnu ».</p>
 */
export interface OwnPostState {
  id: string;
  status: string;
  pinned?: boolean;
  commentsEnabled?: boolean;
  mediaIds: string[];
  caption: string | null;
  editedAt?: string | null;
}

/** Combien de temps le client attend la création puis la publication d'un brouillon. */
export const POST_REQUEST_TIMEOUT_MS = 20_000;

export class PostPublicationError extends Error {
  constructor(public readonly phase: 'create' | 'publish', public readonly cause: unknown) {
    super(phase === 'publish' ? 'Le brouillon a été créé, mais sa publication a échoué.' : 'La création de la publication a échoué.');
  }
}

export const postApi = {
  // C3 M2.2. `timeoutMs` vient de l'appelant parce que lui seul connait la taille
  // du fichier : la FormData ne la porte pas, et son contexte de trace n'en garde
  // qu'un intervalle, volontairement.
  /**
   * Televerse un media.
   *
   * <p><strong>`signal` (G1, R30).</strong> `uploadMediaFormData` l'accepte
   * depuis longtemps, mais cette fonction ne le transmettait pas : aucun de ses
   * appelants ne pouvait donc annuler un envoi en cours. Pour une video de
   * trente secondes sur un reseau mobile camerounais, cela veut dire plusieurs
   * minutes sans aucune sortie possible.</p>
   */
  uploadMedia: async (formData: FormData, onProgress?: (ratio: number) => void, timeoutMs?: number,
      signal?: AbortSignal): Promise<{ data: UploadedMedia }> => {
    // React Native must generate the multipart boundary itself. Supplying a
    // bare multipart Content-Type makes valid Expo assets unreadable by the
    // server on some Android/iOS transports.
    const media = await uploadMediaFormData(formData, '/media', onProgress, timeoutMs, signal) as BackendMedia;
    return {
      data: {
        id: media.id,
        url: absoluteApiUrl(media.contentUrl) ?? media.contentUrl,
        type: media.type.toLowerCase() as UploadedMedia['type'],
      },
    };
  },

  /**
   * Crée le brouillon d'une publication, une seule fois par clé.
   *
   * <p>`Idempotency-Key` est le contrat de R1 : rejouer la même clé rend le brouillon
   * déjà créé plutôt que d'en créer un second. C'est ce qui rend « Réessayer » sûr
   * quand la réponse du serveur s'est perdue après qu'il a écrit.</p>
   */
  createDraft: async (payload: CreatePostPayload, idempotencyKey: string): Promise<string> => {
    try {
      traceMediaRuntime('POST_CREATE_DISPATCHED', { flow: 'post', url: '/posts', mediaCount: payload.media_ids.length });
      const draft = await apiPost<BackendPost>('/posts', {
        caption: payload.caption,
        visibility: 'PUBLIC',
        catalogAssetId: payload.place_id ?? null,
        mediaIds: payload.media_ids,
        hashtags: [],
        ...(payload.target_type && payload.target_id ? { targetType: payload.target_type, targetId: payload.target_id } : {}),
        // C6c L1. L'association canonique, quand ce n'est pas une cible culturelle.
        ...(payload.reference_type && payload.reference_id
          ? { referenceType: payload.reference_type, referenceId: payload.reference_id }
          : {}),
      }, {
        headers: { 'Idempotency-Key': idempotencyKey },
        timeout: POST_REQUEST_TIMEOUT_MS,
        yeyamoTrace: { flow: 'post', stage: 'POST_CREATE' },
      });
      return draft.id;
    } catch (error) {
      traceMediaRuntime('POST_CREATE_ERROR', { flow: 'post', url: '/posts' });
      throw new PostPublicationError('create', error);
    }
  },

  /**
   * Publie un brouillon.
   *
   * <p>Idempotent côté serveur depuis R1 : republier un brouillon déjà publié rend la
   * publication telle quelle, en 200, sans réémettre d'événement. Un nouvel essai
   * n'a donc pas à distinguer « déjà publié » de « à publier ».</p>
   */
  publishDraft: async (draftId: string): Promise<{ data: { id: EntityId } }> => {
    try {
      traceMediaRuntime('POST_PUBLISH_DISPATCHED', { flow: 'post', url: '/posts/{id}/publish' });
      const published = await apiPost<BackendPost>(`/posts/${draftId}/publish`, undefined, {
        timeout: POST_REQUEST_TIMEOUT_MS,
        yeyamoTrace: { flow: 'post', stage: 'POST_PUBLISH' },
      });
      return { data: { id: published.id } };
    } catch (error) {
      traceMediaRuntime('POST_PUBLISH_ERROR', { flow: 'post', url: '/posts/{id}/publish' });
      throw new PostPublicationError('publish', error);
    }
  },

  /**
   * Crée puis publie, en un appel.
   *
   * <p>Conservé pour les appelants qui n'ont pas besoin de reprendre étape par étape.
   * L'écran de publication, lui, appelle `createDraft` et `publishDraft`
   * séparément : c'est la seule façon de ne pas recréer un brouillon qui existe
   * déjà.</p>
   */
  createPost: async (payload: CreatePostPayload, idempotencyKey: string): Promise<{ data: { id: EntityId } }> => {
    const draftId = await postApi.createDraft(payload, idempotencyKey);
    return postApi.publishDraft(draftId);
  },

  deletePost: (postId: EntityId) =>
    apiDelete<void>(`/posts/${postId}`),

  /**
   * Une publication publique, par son identifiant (C6c P4).
   *
   * <p>Sert à savoir si la publication partagée par une story est encore
   * lisible : supprimée, archivée ou privée, le serveur répond 404 et la story
   * reste visible, simplement sans étiquette.</p>
   */
  publicPost: (postId: EntityId) => apiGet<OwnPostState>(`/posts/${postId}`),

  /**
   * L'état exact d'une de ses propres publications (C6c P1).
   *
   * <p>`/posts/me/{id}` et non `/posts/{id}` : la route privée répond aussi pour
   * une publication archivée, que la route publique cache.</p>
   */
  myPost: (postId: EntityId) => apiGet<OwnPostState>(`/posts/me/${postId}`),

  /** Ses propres publications, archives comprises (C6c X3). */
  myPosts: (limit = 50) => apiGet<OwnPostState[]>(`/posts/me?limit=${limit}`),

  /**
   * Épingle la publication sur son profil (C6c P3).
   *
   * <p>Le serveur refuse la quatrième avec 409 `PIN_LIMIT_REACHED` : la limite
   * est la sienne, l'interface ne fait que montrer son refus.</p>
   */
  pin: (postId: EntityId) => apiPut<OwnPostState>(`/posts/${postId}/pin`),

  unpin: (postId: EntityId) => apiDelete<OwnPostState>(`/posts/${postId}/pin`),

  /** Ouvre ou ferme les commentaires. État demandé, jamais bascule (C6c X3). */
  setCommentsEnabled: (postId: EntityId, enabled: boolean) =>
    apiPatch<OwnPostState>(`/posts/${postId}/comments`, { enabled }),

  archive: (postId: EntityId) => apiPost<OwnPostState>(`/posts/${postId}/archive`),

  unarchive: (postId: EntityId) => apiPost<OwnPostState>(`/posts/${postId}/unarchive`),
};
