import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, apiRequest, resetApiClientForTests } from '../lib/apiClient';
import { isServerWakingUp, resetServerStatusForTests } from '../lib/serverStatus';

describe('apiClient', () => {
  beforeEach(() => {
    resetApiClientForTests();
    resetServerStatusForTests();
    localStorage.clear();
    sessionStorage.clear();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; path=/';
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.useRealTimers();
  });

  it('fetches CSRF token before mutating requests, attaches X-XSRF-TOKEN, and never writes tokens to storage', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/auth/csrf') {
        document.cookie = 'XSRF-TOKEN=csrf-123; path=/';
        return new Response(JSON.stringify({ csrfToken: 'csrf-123' }), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        });
      }
      return new Response(JSON.stringify({ ok: true }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    });

    await apiRequest('/auth/login', {
      method: 'POST',
      body: { identifier: '9876543210', password: 'password123', clientType: 'WEB' },
    });

    expect(fetchMock).toHaveBeenCalledTimes(2);
    const [, loginInit] = fetchMock.mock.calls[1];
    const headers = new Headers(loginInit?.headers);
    expect(loginInit?.credentials).toBe('include');
    expect(headers.get('X-XSRF-TOKEN')).toBe('csrf-123');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('performs single-flight refresh on 401 and retries original request', async () => {
    document.cookie = 'XSRF-TOKEN=csrf-xyz; path=/';
    let meCalls = 0;
    let refreshCalls = 0;

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') {
        meCalls += 1;
        if (refreshCalls === 0) {
          return new Response(JSON.stringify({ code: 'UNAUTHENTICATED', message: 'Expired', fields: {} }), {
            status: 401,
          });
        }
        return new Response(JSON.stringify({ id: 'u1', name: 'Asha' }), { status: 200 });
      }
      if (url === '/api/v1/auth/refresh') {
        refreshCalls += 1;
        return new Response(JSON.stringify({ user: { id: 'u1' }, expiresInSeconds: 900 }), { status: 200 });
      }
      return new Response('{}', { status: 404 });
    });

    const user = await apiRequest<{ id: string; name: string }>('/users/me');
    expect(user).toEqual({ id: 'u1', name: 'Asha' });
    expect(refreshCalls).toBe(1);
    expect(meCalls).toBe(3);
  });

  it('marks server waking up on slow requests and 503 responses', async () => {
    vi.useFakeTimers();
    let resolveFetch!: (res: Response) => void;
    vi.spyOn(globalThis, 'fetch').mockImplementation(
      () =>
        new Promise<Response>((resolve) => {
          resolveFetch = resolve;
        }),
    );

    const promise = apiRequest('/health/live');
    expect(isServerWakingUp()).toBe(false);
    await vi.advanceTimersByTimeAsync(3600);
    expect(isServerWakingUp()).toBe(true);

    resolveFetch(
      new Response(JSON.stringify({ code: 'SERVER_WAKING_UP', message: 'Waking up', fields: {} }), {
        status: 503,
      }),
    );
    await expect(promise).rejects.toMatchObject({ status: 503, code: 'SERVER_WAKING_UP' });
    expect(isServerWakingUp()).toBe(true);
  });

  it('parses structured backend validation errors', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(
        JSON.stringify({
          code: 'VALIDATION_ERROR',
          message: 'One or more fields are invalid.',
          fields: { phone: 'Must be a 10-digit number.' },
        }),
        { status: 400 },
      ),
    );

    try {
      await apiRequest('/auth/register', { method: 'POST', body: {} });
      expect.unreachable('Expected ApiError');
    } catch (err) {
      expect(err).toBeInstanceOf(ApiError);
      const apiErr = err as ApiError;
      expect(apiErr.status).toBe(400);
      expect(apiErr.fields.phone).toBe('Must be a 10-digit number.');
    }
  });
});
