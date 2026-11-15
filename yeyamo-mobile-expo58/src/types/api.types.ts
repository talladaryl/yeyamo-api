// ─── Generic API Wrappers ───────────────────────────────────────────────────

export interface ApiResponse<T> {
  data: T;
  message?: string;
  status: number;
}

export interface PaginatedResponse<T> {
  data: T[];
  meta: {
    current_page: number;
    last_page: number;
    per_page: number;
    total: number;
  };
  links: {
    first: string | null;
    last: string | null;
    prev: string | null;
    next: string | null;
  };
}

export interface ApiError {
  code?: string;
  message: string;
  details?: { field?: string; message?: string }[];
  correlationId?: string;
  errors?: Record<string, string[]>;
  status?: number;
}
/**
 * Transport class of a failure, which decides the wording when the business
 * code has no French translation, and lets a screen tell "this service is off"
 * apart from "this request was wrong".
 */
export type ApiErrorKind = 'network' | 'timeout' | 'service_unavailable' | 'server' | 'client';

export interface AppApiError {
  status?: number;
  code?: string;
  kind?: ApiErrorKind;
  message: string;
  /** Raw backend sentence, for development traces only — never displayed. */
  backendMessage?: string;
  /** Value of the Gateway's X-Gateway-Fallback-Reason header, when present. */
  fallbackReason?: string;
  fieldErrors?: Record<string, string>;
  correlationId?: string;
  axiosCode?: string;
  requestUrl?: string;
  method?: string;
  isNetworkError?: boolean;
}

declare module '@tanstack/react-query' {
  interface Register {
    defaultError: AppApiError;
  }
}

// ─── Shared Entities ────────────────────────────────────────────────────────

export type EntityId = string | number;

export interface UserSummary {
  id: EntityId;
  username: string;
  display_name: string;
  avatar_url: string | null;
  is_verified: boolean;
  user_type?: 'local' | 'diaspora' | 'partner' | string;
}

export interface MediaAttachment {
  id: EntityId;
  url: string;
  thumbnail_url: string | null;
  type: 'image' | 'video';
  width: number;
  height: number;
  duration_seconds: number | null;
}
