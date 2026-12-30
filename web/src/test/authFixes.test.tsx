import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, useLocation } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MotionConfig } from 'framer-motion';
import { AuthProvider } from '../auth/AuthContext';
import { AppRoutes } from '../App';
import { ApiError, createApiClient, resetApiClientForTests } from '../lib/apiClient';
import { isServerWakingUp, resetServerStatusForTests } from '../lib/serverStatus';
import type { UserProfile } from '../lib/types';

const CUSTOMER_USER: UserProfile = {
  id: 'cust-1',
  name: 'Aarav Patel',
  phone: '9876543210',
  email: 'aarav@example.com',
  role: 'CUSTOMER',
  status: 'ACTIVE',
  mustChangePassword: false,
  privacyAcceptedAt: '2026-12-29T00:00:00Z',
  shopId: null,
};

const STAFF_USER: UserProfile = {
  id: 'staff-1',
  name: 'Ravi',
  phone: '9999988888',
  email: null,
  role: 'STAFF',
  status: 'ACTIVE',
  mustChangePassword: true,
  privacyAcceptedAt: null,
  shopId: 'shop-1',
};

function mockJson(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function LocationProbe() {
  const { pathname } = useLocation();
  return <div data-testid="pathname">{pathname}</div>;
}

function renderWithApp(initialRoute: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <MotionConfig reducedMotion="user">
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[initialRoute]}>
          <AuthProvider>
            <LocationProbe />
            <AppRoutes />
          </AuthProvider>
        </MemoryRouter>
      </QueryClientProvider>
    </MotionConfig>,
  );
}

describe('Phase 6.1 auth bug regressions', () => {
  const originalLocks = Object.getOwnPropertyDescriptor(navigator, 'locks');

  beforeEach(() => {
    resetApiClientForTests();
    resetServerStatusForTests();
    document.cookie = 'XSRF-TOKEN=test-csrf; path=/';
  });

  afterEach(() => {
    vi.restoreAllMocks();
    if (originalLocks) {
      Object.defineProperty(navigator, 'locks', originalLocks);
    } else {
      Reflect.deleteProperty(navigator, 'locks');
    }
  });

  it('serializes cross-tab refresh via navigator.locks across two separate API client instances', async () => {
    const lockNames: string[] = [];
    let chain = Promise.resolve();
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      value: {
        request: async <T,>(name: string, cb: () => Promise<T>): Promise<T> => {
          lockNames.push(name);
          const prev = chain;
          let release!: () => void;
          chain = new Promise<void>((resolve) => {
            release = resolve;
          });
          await prev;
          try {
            return await cb();
          } finally {
            release();
          }
        },
      },
    });

    let accessValid = false;
    let refreshCalls = 0;

    const sharedFetch: typeof fetch = vi.fn(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me' || url === '/api/v1/data') {
        return accessValid
          ? mockJson({ ok: true, id: 'u1' })
          : mockJson({ code: 'UNAUTHENTICATED', message: 'Expired', fields: {} }, 401);
      }
      if (url === '/api/v1/auth/refresh') {
        refreshCalls += 1;
        await new Promise((resolve) => setTimeout(resolve, 15));
        accessValid = true;
        return mockJson({ user: CUSTOMER_USER, expiresInSeconds: 900 });
      }
      return mockJson({}, 404);
    });

    // Two separate client instances simulate two browser tabs with independent pendingRefresh state.
    const tabA = createApiClient(sharedFetch);
    const tabB = createApiClient(sharedFetch);

    const [resA, resB] = await Promise.all([
      tabA.request<{ ok: boolean }>('/data'),
      tabB.request<{ ok: boolean }>('/data'),
    ]);

    expect(resA.ok).toBe(true);
    expect(resB.ok).toBe(true);
    expect(refreshCalls).toBe(1);
    expect(lockNames).toEqual(['safora-refresh', 'safora-refresh']);
  });

  it('falls back safely when navigator.locks is unavailable', async () => {
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      value: undefined,
    });

    let accessValid = false;
    let refreshCalls = 0;
    const mockFetch: typeof fetch = vi.fn(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me' || url === '/api/v1/protected') {
        return accessValid
          ? mockJson({ ok: true })
          : mockJson({ code: 'UNAUTHENTICATED', message: 'Expired', fields: {} }, 401);
      }
      if (url === '/api/v1/auth/refresh') {
        refreshCalls += 1;
        accessValid = true;
        return mockJson({ user: CUSTOMER_USER, expiresInSeconds: 900 });
      }
      return mockJson({}, 404);
    });

    const client = createApiClient(mockFetch);
    const res = await client.request<{ ok: boolean }>('/protected');
    expect(res.ok).toBe(true);
    expect(refreshCalls).toBe(1);
  });

  it('handles network error on retried request after successful refresh as SERVER_WAKING_UP', async () => {
    let accessValid = false;
    const mockFetch: typeof fetch = vi.fn(async (input) => {
      const url = String(input);
      if (url === '/api/v1/protected') {
        if (!accessValid) {
          return mockJson({ code: 'UNAUTHENTICATED', message: 'Expired', fields: {} }, 401);
        }
        throw new TypeError('Connection reset');
      }
      if (url === '/api/v1/users/me') {
        return mockJson({ code: 'UNAUTHENTICATED', message: 'Expired', fields: {} }, 401);
      }
      if (url === '/api/v1/auth/refresh') {
        accessValid = true;
        return mockJson({ user: CUSTOMER_USER, expiresInSeconds: 900 });
      }
      return mockJson({}, 404);
    });

    const client = createApiClient(mockFetch);
    await expect(client.request('/protected')).rejects.toMatchObject({
      status: 503,
      code: 'SERVER_WAKING_UP',
    });
    expect(isServerWakingUp()).toBe(true);
  });

  it('propagates 429, 5xx, and network errors from refresh without signing user out', async () => {
    const scenarios = [
      () => mockJson({ code: 'RATE_LIMITED', message: 'Too many requests.', fields: {} }, 429),
      () => mockJson({ code: 'INTERNAL_ERROR', message: 'Boom', fields: {} }, 500),
      () => {
        throw new TypeError('Offline');
      },
    ];

    for (const refreshImpl of scenarios) {
      const mockFetch: typeof fetch = vi.fn(async (input) => {
        const url = String(input);
        if (url === '/api/v1/auth/refresh') {
          return refreshImpl();
        }
        return mockJson({ code: 'UNAUTHENTICATED', message: 'Expired', fields: {} }, 401);
      });
      const client = createApiClient(mockFetch);
      await expect(client.request('/users/me')).rejects.toBeInstanceOf(ApiError);
      try {
        await client.request('/users/me');
        expect.unreachable('Expected error');
      } catch (err) {
        const apiErr = err as ApiError;
        expect([429, 500, 503]).toContain(apiErr.status);
      }
    }
  });

  it('keeps user signed in and shows error when logout fails with 403 CSRF, 429, or 500', async () => {
    const failureStatuses = [
      () => mockJson({ code: 'FORBIDDEN', message: 'Invalid CSRF token.', fields: {} }, 403),
      () => mockJson({ code: 'RATE_LIMITED', message: 'Too many requests.', fields: {} }, 429),
      () => mockJson({ code: 'INTERNAL_ERROR', message: 'Server error.', fields: {} }, 500),
    ];

    for (const logoutResp of failureStatuses) {
      const user = userEvent.setup();
      vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
        const url = String(input);
        if (url === '/api/v1/users/me') return mockJson(CUSTOMER_USER);
        if (url === '/api/v1/auth/logout') return logoutResp();
        return mockJson({}, 404);
      });

      const { unmount } = renderWithApp('/account');
      expect(await screen.findByRole('heading', { name: /^account$/i })).toBeInTheDocument();

      await user.click(screen.getByRole('button', { name: /^logout$/i }));
      expect(await screen.findByText('Could not logout. Please try again.')).toBeInTheDocument();
      expect(screen.getByTestId('pathname')).toHaveTextContent('/account');
      unmount();
    }
  });

  it('clears local session when logout returns 401 or ACCOUNT_SUSPENDED', async () => {
    const responses = [
      () => mockJson({ code: 'UNAUTHENTICATED', message: 'Expired', fields: {} }, 401),
      () => mockJson({ code: 'ACCOUNT_SUSPENDED', message: 'Suspended', fields: {} }, 403),
    ];

    for (const logoutResp of responses) {
      const user = userEvent.setup();
      vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
        const url = String(input);
        if (url === '/api/v1/users/me') return mockJson(CUSTOMER_USER);
        if (url === '/api/v1/auth/logout') return logoutResp();
        return mockJson({}, 404);
      });

      const { unmount } = renderWithApp('/account');
      expect(await screen.findByRole('heading', { name: /^account$/i })).toBeInTheDocument();

      await user.click(screen.getByRole('button', { name: /^logout$/i }));
      expect(await screen.findByRole('heading', { name: /skip the wait at the wash/i })).toBeInTheDocument();
      expect(screen.getByTestId('pathname')).toHaveTextContent('/');
      unmount();
    }
  });

  it('keeps user signed in and shows error on ChangePasswordPage when logout fails with network error', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') return mockJson(STAFF_USER);
      if (url === '/api/v1/auth/logout') {
        throw new TypeError('Network failed');
      }
      return mockJson({}, 404);
    });

    renderWithApp('/change-password');
    expect(await screen.findByRole('heading', { name: /update your password/i })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^logout$/i }));
    expect(await screen.findByText('Could not logout. Please try again.')).toBeInTheDocument();
    expect(screen.getByTestId('pathname')).toHaveTextContent('/change-password');
  });

  it('shows Try again instead of redirecting to /login when refresh returns 429 or 500', async () => {
    for (const status of [429, 500]) {
      vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
        const url = String(input);
        if (url === '/api/v1/users/me') {
          return mockJson({ code: 'UNAUTHENTICATED', message: 'Expired', fields: {} }, 401);
        }
        if (url === '/api/v1/auth/refresh') {
          return mockJson({ code: status === 429 ? 'RATE_LIMITED' : 'INTERNAL_ERROR', message: 'Error', fields: {} }, status);
        }
        return mockJson({}, 404);
      });

      const { unmount } = renderWithApp('/app');
      expect(await screen.findByRole('button', { name: /try again/i })).toBeInTheDocument();
      expect(screen.getByTestId('pathname')).toHaveTextContent('/app');
      unmount();
    }
  });

  it('treats 403 ACCOUNT_SUSPENDED from refresh as signed out and redirects to /login', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') {
        return mockJson({ code: 'UNAUTHENTICATED', message: 'Expired', fields: {} }, 401);
      }
      if (url === '/api/v1/auth/refresh') {
        return mockJson({ code: 'ACCOUNT_SUSPENDED', message: 'Account suspended.', fields: {} }, 403);
      }
      return mockJson({}, 404);
    });

    renderWithApp('/app');
    expect(await screen.findByRole('heading', { name: /^login$/i })).toBeInTheDocument();
    expect(screen.getByTestId('pathname')).toHaveTextContent('/login');
  });

  it('customer login lands on /app', async () => {
    const user = userEvent.setup();
    let loggedIn = false;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') {
        return loggedIn
          ? mockJson(CUSTOMER_USER)
          : mockJson({ code: 'UNAUTHENTICATED', message: 'No session', fields: {} }, 401);
      }
      if (url === '/api/v1/auth/refresh') {
        return mockJson({ code: 'INVALID_TOKEN', message: 'No refresh', fields: {} }, 401);
      }
      if (url.startsWith('/api/v1/shops?')) {
        return mockJson({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      }
      if (url === '/api/v1/auth/login') {
        loggedIn = true;
        return mockJson({ user: CUSTOMER_USER, expiresInSeconds: 900 });
      }
      return mockJson({}, 404);
    });

    renderWithApp('/login');
    await user.type(screen.getByLabelText(/phone or email/i), '9876543210');
    await user.type(screen.getByLabelText(/^password$/i), 'Password123!');
    await user.click(screen.getByRole('button', { name: /^login$/i }));

    expect(await screen.findByRole('heading', { name: /find a wash/i })).toBeInTheDocument();
    expect(screen.getByTestId('pathname')).toHaveTextContent('/app');
  });

  it('staff forced password change lands on /partner and stays there', async () => {
    const user = userEvent.setup();
    let changed = false;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') {
        return mockJson({ ...STAFF_USER, mustChangePassword: !changed });
      }
      if (url === '/api/v1/auth/change-password') {
        changed = true;
        return mockJson({ message: 'Password updated.' });
      }
      if (url === '/api/v1/shops/mine') {
        return mockJson({ items: [] });
      }
      return mockJson({}, 404);
    });

    renderWithApp('/partner');
    expect(await screen.findByRole('heading', { name: /update your password/i })).toBeInTheDocument();
    expect(screen.getByTestId('pathname')).toHaveTextContent('/change-password');

    await user.type(screen.getByLabelText(/temporary password/i), 'TempPass123!');
    await user.type(screen.getByLabelText(/^new password$/i), 'NewStrong123!');
    await user.type(screen.getByLabelText(/confirm new password/i), 'NewStrong123!');
    await user.click(screen.getByRole('button', { name: /save new password/i }));

    expect(await screen.findByRole('heading', { name: /partner workspace/i })).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getByTestId('pathname')).toHaveTextContent('/partner');
      expect(screen.queryByRole('heading', { name: /update your password/i })).not.toBeInTheDocument();
    });
  });
});
