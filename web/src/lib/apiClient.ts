import { markServerWakingError, trackRequestWakeUp } from './serverStatus';
import type { ApiErrorBody } from './types';

const API_BASE = '/api/v1';
const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS']);
const CSRF_COOKIE_NAME = 'XSRF-TOKEN';
const CSRF_HEADER_NAME = 'X-XSRF-TOKEN';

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
      return new ApiError(response.status, {
        code: 'SERVER_WAKING_UP',
        message: 'Our server is waking up. Please wait a moment and try again.',
        fields: {},
      });
    }
    return new ApiError(response.status, {
      code: 'REQUEST_FAILED',
      message: 'Something went wrong. Please try again.',
      fields: {},
    });
  }
}

let pendingCsrfFetch: Promise<string | null> | null = null;

async function ensureCsrfToken(): Promise<string | null> {
  const existing = readCookie(CSRF_COOKIE_NAME);
  if (existing) {
    return existing;
  }
  if (!pendingCsrfFetch) {
    pendingCsrfFetch = (async () => {
      try {
        const res = await fetch(`${API_BASE}/auth/csrf`, {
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

let pendingRefresh: Promise<boolean> | null = null;

async function tryRefreshSession(): Promise<boolean> {
  if (!pendingRefresh) {
    pendingRefresh = (async () => {
      try {
        const csrfToken = await ensureCsrfToken();
        const headers = new Headers({ 'Content-Type': 'application/json' });
        if (csrfToken) {
          headers.set(CSRF_HEADER_NAME, csrfToken);
        }
        const res = await fetch(`${API_BASE}/auth/refresh`, {
          method: 'POST',
          credentials: 'include',
          headers,
          body: '{}',
        });
        return res.ok;
      } catch {
        return false;
      } finally {
        pendingRefresh = null;
      }
    })();
  }
  return pendingRefresh;
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  skipAuthRefresh?: boolean;
  signal?: AbortSignal;
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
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
      return fetch(`${API_BASE}${path}`, {
        method,
        credentials: 'include',
        headers,
        body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
        signal: options.signal,
      });
    };

    let response: Response;
    try {
      response = await execute();
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') {
        throw err;
      }
      markServerWakingError(true);
      throw new ApiError(503, {
        code: 'SERVER_WAKING_UP',
        message: 'Our server is waking up. Please wait a moment and try again.',
        fields: {},
      });
    }

    if (
      response.status === 401 &&
      !options.skipAuthRefresh &&
      !path.startsWith('/auth/login') &&
      !path.startsWith('/auth/register') &&
      !path.startsWith('/auth/admin/verify-totp') &&
      !path.startsWith('/auth/refresh')
    ) {
      const refreshed = await tryRefreshSession();
      if (refreshed) {
        response = await execute();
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

export function resetApiClientForTests(): void {
  pendingCsrfFetch = null;
  pendingRefresh = null;
}
