import { markServerWakingError, trackRequestWakeUp } from './serverStatus';
import type { ApiErrorBody } from './types';

const API_BASE = '/api/v1';
const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS']);
const CSRF_COOKIE_NAME = 'XSRF-TOKEN';
const CSRF_HEADER_NAME = 'X-XSRF-TOKEN';
const REFRESH_LOCK_NAME = 'safora-refresh';

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fields: Record<string, string>;

  constructor(status: number, body: ApiErrorBody) {
    super(body.message);
    this.name = 'ApiError';
    this.status = status;
    this.code = body.code;
    this.fields = body.fields ?? {};
  }

  get isWakingUp(): boolean {
    return (
      this.code === 'SERVER_WAKING_UP' ||
      this.status === 502 ||
      this.status === 503 ||
      this.status === 504
    );
  }
}

export function isSignedOutError(err: unknown): boolean {
  return (
    err instanceof ApiError &&
    (err.status === 401 || (err.status === 403 && err.code === 'ACCOUNT_SUSPENDED'))
  );
}

function wakingUpError(): ApiError {
  return new ApiError(503, {
    code: 'SERVER_WAKING_UP',
    message: 'Our server is waking up. Please wait a moment and try again.',
    fields: {},
  });
}

function readCookie(name: string): string | null {
  if (typeof document === 'undefined') {
    return null;
  }
  const cookies = document.cookie ? document.cookie.split(';') : [];
  for (const part of cookies) {
    const trimmed = part.trim();
    const eqIndex = trimmed.indexOf('=');
    if (eqIndex <= 0) {
      continue;
    }
    const key = trimmed.slice(0, eqIndex);
    if (key === name) {
      return decodeURIComponent(trimmed.slice(eqIndex + 1));
    }
  }
  return null;
}

async function parseError(response: Response): Promise<ApiError> {
  try {
    const data = (await response.json()) as Partial<ApiErrorBody>;
    return new ApiError(response.status, {
      code: data.code ?? (response.status >= 500 ? 'INTERNAL_ERROR' : 'REQUEST_FAILED'),
      message:
        data.message ??
        (response.status === 502 || response.status === 503 || response.status === 504
          ? 'Our server is waking up. Please wait a moment and try again.'
          : 'Something went wrong. Please try again.'),
      fields: data.fields && typeof data.fields === 'object' ? data.fields : {},
    });
  } catch {
    if (response.status === 502 || response.status === 503 || response.status === 504) {
      return wakingUpError();
    }
    return new ApiError(response.status, {
      code: 'REQUEST_FAILED',
      message: 'Something went wrong. Please try again.',
      fields: {},
    });
  }
}

type RefreshOutcome =
  | { ok: true }
  | { ok: false; signedOut: true; error: ApiError }
  | { ok: false; signedOut: false; error: ApiError };

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  skipAuthRefresh?: boolean;
  signal?: AbortSignal;
}

interface LockManagerLike {
  request<T>(name: string, callback: () => Promise<T>): Promise<T>;
}

function getNavigatorLocks(): LockManagerLike | null {
  if (typeof navigator === 'undefined') {
    return null;
  }
  const locks = (navigator as Navigator & { locks?: LockManagerLike }).locks;
  return locks && typeof locks.request === 'function' ? locks : null;
}

export interface ApiClient {
  request<T>(path: string, options?: RequestOptions): Promise<T>;
  reset(): void;
}

export function createApiClient(customFetch?: typeof fetch): ApiClient {
  const fetchFn: typeof fetch = customFetch ?? ((input, init) => globalThis.fetch(input, init));

  let pendingCsrfFetch: Promise<string | null> | null = null;
  let pendingRefresh: Promise<RefreshOutcome> | null = null;

  async function ensureCsrfToken(): Promise<string | null> {
    const existing = readCookie(CSRF_COOKIE_NAME);
    if (existing) {
      return existing;
    }
    if (!pendingCsrfFetch) {
      pendingCsrfFetch = (async () => {
        try {
          const res = await fetchFn(`${API_BASE}/auth/csrf`, {
            method: 'GET',
            credentials: 'include',
          });
          if (!res.ok) {
            return readCookie(CSRF_COOKIE_NAME);
          }
          const data = (await res.json()) as { csrfToken?: string };
          return data.csrfToken ?? readCookie(CSRF_COOKIE_NAME);
        } catch {
          return readCookie(CSRF_COOKIE_NAME);
        } finally {
          pendingCsrfFetch = null;
        }
      })();
    }
    return pendingCsrfFetch;
  }

  async function runRefreshInsideLock(): Promise<RefreshOutcome> {
    // Inside the cross-tab lock, check /users/me first so we don't reuse a refresh token another tab already rotated.
    let meRes: Response;
    try {
      meRes = await fetchFn(`${API_BASE}/users/me`, {
        method: 'GET',
        credentials: 'include',
      });
    } catch {
      const err = wakingUpError();
      markServerWakingError(true);
      return { ok: false, signedOut: false, error: err };
    }

    if (meRes.ok) {
      return { ok: true };
    }

    if (meRes.status !== 401) {
      const err = await parseError(meRes);
      if (err.isWakingUp) {
        markServerWakingError(true);
      }
      return { ok: false, signedOut: isSignedOutError(err), error: err };
    }

    // Still unauthenticated inside the lock — perform the actual refresh.
    const csrfToken = await ensureCsrfToken();
    const headers = new Headers({ 'Content-Type': 'application/json' });
    if (csrfToken) {
      headers.set(CSRF_HEADER_NAME, csrfToken);
    }

    let refreshRes: Response;
    try {
      refreshRes = await fetchFn(`${API_BASE}/auth/refresh`, {
        method: 'POST',
        credentials: 'include',
        headers,
        body: '{}',
      });
    } catch {
      const err = wakingUpError();
      markServerWakingError(true);
      return { ok: false, signedOut: false, error: err };
    }

    if (refreshRes.ok) {
      return { ok: true };
    }

    const err = await parseError(refreshRes);
    if (err.isWakingUp) {
      markServerWakingError(true);
    }
    return { ok: false, signedOut: isSignedOutError(err), error: err };
  }

  async function tryRefreshSession(): Promise<RefreshOutcome> {
    if (!pendingRefresh) {
      const locks = getNavigatorLocks();
      pendingRefresh = (
        locks ? locks.request(REFRESH_LOCK_NAME, runRefreshInsideLock) : runRefreshInsideLock()
      ).finally(() => {
        pendingRefresh = null;
      });
    }
    return pendingRefresh;
  }

  async function performFetch(execute: () => Promise<Response>): Promise<Response> {
    try {
      return await execute();
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') {
        throw err;
      }
      markServerWakingError(true);
      throw wakingUpError();
    }
  }

  async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
    const method = (options.method ?? 'GET').toUpperCase();
    const stopWakeTimer = trackRequestWakeUp();

    try {
      const execute = async (): Promise<Response> => {
        const headers = new Headers();
        if (options.body !== undefined) {
          headers.set('Content-Type', 'application/json');
        }
        if (!SAFE_METHODS.has(method)) {
          const csrfToken = await ensureCsrfToken();
          if (csrfToken) {
            headers.set(CSRF_HEADER_NAME, csrfToken);
          }
        }
        return fetchFn(`${API_BASE}${path}`, {
          method,
          credentials: 'include',
          headers,
          body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
          signal: options.signal,
        });
      };

      let response = await performFetch(execute);

      if (
        response.status === 401 &&
        !options.skipAuthRefresh &&
        !path.startsWith('/auth/login') &&
        !path.startsWith('/auth/register') &&
        !path.startsWith('/auth/admin/verify-totp') &&
        !path.startsWith('/auth/refresh')
      ) {
        const firstError = await parseError(response);
        if (firstError.code === 'INVALID_CREDENTIALS') {
          throw firstError;
        }
        const refreshOutcome = await tryRefreshSession();
        if (refreshOutcome.ok) {
          response = await performFetch(execute);
        } else {
          throw refreshOutcome.error;
        }
      }

      if (response.status === 502 || response.status === 503 || response.status === 504) {
        const apiErr = await parseError(response);
        markServerWakingError(apiErr.isWakingUp);
        throw apiErr;
      }

      markServerWakingError(false);

      if (!response.ok) {
        throw await parseError(response);
      }

      if (response.status === 204) {
        return undefined as T;
      }

      return (await response.json()) as T;
    } finally {
      stopWakeTimer();
    }
  }

  return {
    request,
    reset() {
      pendingCsrfFetch = null;
      pendingRefresh = null;
    },
  };
}

const defaultClient = createApiClient();

export function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  return defaultClient.request<T>(path, options);
}

export function resetApiClientForTests(): void {
  defaultClient.reset();
}
