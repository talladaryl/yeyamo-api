import { apiDelete, apiGet, apiPost } from '@/services/api/client';
import type {
  AdventurePlanDetail,
  AdventurePlanPage,
  AdventurePlanPreview,
  AdventurePlanRequest,
  AdventureSkipResponse,
} from './adventure.types';

const basePath = '/explore/adventure-plans';

export const adventureApi = {
  previewAdventurePlan: (request: AdventurePlanRequest) =>
    apiPost<AdventurePlanPreview>(`${basePath}/preview`, request),
  /**
   * Enregistre un planning, UNE SEULE FOIS (AP 2.1 c).
   *
   * <p><strong>Le défaut fermé.</strong> Le serveur posait un identifiant neuf à
   * chaque appel : un double appui, ou un renvoi après un réseau coupé, créait
   * deux plannings identiques dans « Mes plannings ».</p>
   *
   * <p>La clé est fournie par l'APPELANT, et non fabriquée ici : elle doit
   * survivre au renvoi. Une clé créée dans cette fonction serait neuve à chaque
   * tentative, donc inutile — c'est exactement le piège que cette route
   * corrige.</p>
   */
  createAdventurePlan: (request: AdventurePlanRequest, idempotencyKey: string) =>
    apiPost<AdventurePlanDetail>(basePath, request, {
      headers: { 'Idempotency-Key': idempotencyKey },
    }),
  getAdventurePlans: (page = 0, size = 20) =>
    apiGet<AdventurePlanPage>(basePath, { params: { page, size } }),
  getAdventurePlan: (planId: string) =>
    apiGet<AdventurePlanDetail>(`${basePath}/${encodeURIComponent(planId)}`),
  deleteAdventurePlan: (planId: string) =>
    apiDelete<void>(`${basePath}/${encodeURIComponent(planId)}`),
  skipAdventureRecommendation: (planId: string, recommendationId: string) =>
    apiPost<AdventureSkipResponse>(`${basePath}/${encodeURIComponent(planId)}/recommendations/${encodeURIComponent(recommendationId)}/skip`),
};
