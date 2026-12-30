import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MotionConfig } from 'framer-motion';
import { AuthProvider } from '../auth/AuthContext';
import { AppRoutes } from '../App';
import { resetApiClientForTests } from '../lib/apiClient';
import { resetServerStatusForTests } from '../lib/serverStatus';
import type { UserProfile } from '../lib/types';

function renderAt(initialRoute: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <MotionConfig reducedMotion="user">
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[initialRoute]}>
          <AuthProvider>
            <AppRoutes />
          </AuthProvider>
        </MemoryRouter>
      </QueryClientProvider>
    </MotionConfig>,
  );
}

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

const STAFF_TEMP_USER: UserProfile = {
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

const ADMIN_USER: UserProfile = {
  id: 'admin-1',
  name: 'Admin',
  phone: '9000000001',
  email: 'admin@example.com',
  role: 'ADMIN',
  status: 'ACTIVE',
  mustChangePassword: false,
  privacyAcceptedAt: null,
  shopId: null,
};

function mockJson(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('Web app auth and routing flows', () => {
  beforeEach(() => {
    resetApiClientForTests();
    resetServerStatusForTests();
    localStorage.clear();
    sessionStorage.clear();
    document.cookie = 'XSRF-TOKEN=test-csrf; path=/';
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('renders clean landing page with Login/Signup copy, no badge, no progress bar, and no fake reviews', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      mockJson({ code: 'UNAUTHENTICATED', message: 'Not signed in', fields: {} }, 401),
    );
    renderAt('/');

    expect(await screen.findByRole('heading', { name: /skip the wait at the wash/i })).toBeInTheDocument();
    expect(document.body.textContent).not.toMatch(/online booking & live walk-in queues/i);
    expect(document.body.textContent).not.toMatch(/live queue progress indicator/i);
    expect(document.body.textContent).not.toMatch(/text \+ color labels/i);
    expect(document.body.textContent).not.toMatch(/sign in|sign up|create account|create free account/i);
    expect(document.body.textContent).not.toMatch(/stars|reviews|testimonials|5\.0|4\.9|10,000\+/i);
    expect(screen.queryByRole('link', { name: /staff login/i })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: /register your shop/i })).toHaveAttribute('href', '/signup?role=OWNER');
    expect(screen.getAllByRole('link', { name: /^login$/i })).toHaveLength(1);
    expect(screen.getAllByRole('link', { name: /^signup$/i })).toHaveLength(1);
    const nav = screen.getByRole('navigation', { name: /main navigation/i });
    expect(within(nav).getByRole('link', { name: /^login$/i })).toBeInTheDocument();
    expect(within(nav).getByRole('link', { name: /^signup$/i })).toBeInTheDocument();
    const illustration = screen.getByTestId('hero-illustration');
    expect(illustration).toHaveClass('w-full', 'max-w-[340px]', 'lg:max-w-[460px]');
    expect(illustration.parentElement).not.toHaveClass('hidden');
    expect(document.querySelectorAll('.safora-wave-track')).toHaveLength(2);
  });

  it('validates signup and displays draft privacy notice before registering', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me' || url === '/api/v1/auth/refresh') {
        return mockJson({ code: 'UNAUTHENTICATED', message: 'No session', fields: {} }, 401);
      }
      if (url.startsWith('/api/v1/shops?')) {
        return mockJson({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      }
      if (url === '/api/v1/auth/register') {
        return mockJson({ user: CUSTOMER_USER, expiresInSeconds: 900 }, 201);
      }
      return mockJson({}, 404);
    });

    renderAt('/signup');
    expect(screen.getByRole('heading', { name: /^signup$/i })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /^signup$/i }));
    expect(await screen.findByText(/enter your full name/i)).toBeInTheDocument();
    expect(screen.getByText(/accept the draft privacy notice/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /privacy notice \(draft for testing\)/i }));
    const dialog = screen.getByRole('dialog');
    expect(dialog).toBeInTheDocument();
    expect(within(dialog).getByText('Draft for testing')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /close notice/i }));

    await user.type(screen.getByLabelText(/full name/i), 'Aarav Patel');
    await user.type(screen.getByLabelText(/mobile number/i), '9876543210');
    await user.type(screen.getByLabelText(/email address/i), 'aarav@example.com');
    await user.type(screen.getByLabelText(/^password$/i), 'Password123!');
    await user.click(screen.getByRole('checkbox'));
    await user.click(screen.getByRole('button', { name: /^signup$/i }));

    expect(await screen.findByRole('heading', { name: /find a wash/i })).toBeInTheDocument();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('routes admin login through in-memory TOTP step', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me' || url === '/api/v1/auth/refresh') {
        return mockJson({ code: 'UNAUTHENTICATED', message: 'No session', fields: {} }, 401);
      }
      if (url === '/api/v1/auth/login') {
        return mockJson({ mfaRequired: true, mfaChallengeToken: 'mem-only-token' });
      }
      if (url === '/api/v1/auth/admin/verify-totp') {
        return mockJson({ user: ADMIN_USER, expiresInSeconds: 900 });
      }
      if (url.startsWith('/api/v1/admin/shops?')) {
        return mockJson({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
      }
      return mockJson({}, 404);
    });

    renderAt('/login');
    await user.type(screen.getByLabelText(/phone or email/i), 'admin@example.com');
    await user.type(screen.getByLabelText(/^password$/i), 'AdminPassword123!');
    await user.click(screen.getByRole('button', { name: /^login$/i }));

    expect(await screen.findByRole('heading', { name: /enter authenticator code/i })).toBeInTheDocument();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    await user.type(screen.getByLabelText(/6-digit totp code/i), '123456');
    await user.click(screen.getByRole('button', { name: /verify and login/i }));

    expect(await screen.findByRole('heading', { name: /admin shops/i })).toBeInTheDocument();
  });

  it('redirects directly opened /login/admin-totp back to /login when no in-memory token exists', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      mockJson({ code: 'UNAUTHENTICATED', message: 'No session', fields: {} }, 401),
    );
    renderAt('/login/admin-totp');
    expect(await screen.findByRole('heading', { name: /^login$/i })).toBeInTheDocument();
  });

  it('forces staff with mustChangePassword onto /change-password and clears after update', async () => {
    const user = userEvent.setup();
    let updated = false;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') {
        return mockJson({ ...STAFF_TEMP_USER, mustChangePassword: !updated });
      }
      if (url === '/api/v1/auth/change-password') {
        updated = true;
        return mockJson({ message: 'Password updated.' });
      }
      if (url === '/api/v1/shops/mine') {
        return mockJson({ items: [] });
      }
      return mockJson({}, 404);
    });

    renderAt('/partner');
    expect(await screen.findByRole('heading', { name: /update your password/i })).toBeInTheDocument();

    await user.type(screen.getByLabelText(/temporary password/i), 'TempPass123!');
    await user.type(screen.getByLabelText(/^new password$/i), 'NewStrong123!');
    await user.type(screen.getByLabelText(/confirm new password/i), 'NewStrong123!');
    await user.click(screen.getByRole('button', { name: /save new password/i }));

    expect(await screen.findByRole('heading', { name: /partner workspace/i })).toBeInTheDocument();
  });

  it('prevents customer from accessing /admin, renders 4-item customer bottom nav, and supports logout from Account', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') {
        return mockJson(CUSTOMER_USER);
      }
      if (url.startsWith('/api/v1/shops?')) {
        return mockJson({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      }
      if (url === '/api/v1/auth/logout') {
        return new Response(null, { status: 204 });
      }
      return mockJson({}, 404);
    });

    renderAt('/admin');
    expect(await screen.findByRole('heading', { name: /find a wash/i })).toBeInTheDocument();

    const sidebarNav = screen.getByRole('navigation', { name: /workspace navigation/i });
    const bottomNav = screen.getByRole('navigation', { name: /bottom navigation/i });
    expect(within(bottomNav).getAllByRole('link')).toHaveLength(4);
    for (const nav of [sidebarNav, bottomNav]) {
      expect(within(nav).getByRole('link', { name: /^shops$/i })).toHaveAttribute('href', '/app');
      expect(within(nav).getByRole('link', { name: /^bookings$/i })).toHaveAttribute('href', '/app/bookings');
      expect(within(nav).getByRole('link', { name: /^vehicles$/i })).toHaveAttribute('href', '/app/vehicles');
      expect(within(nav).getByRole('link', { name: /^account$/i })).toHaveAttribute('href', '/account');
    }

    await user.click(within(bottomNav).getByRole('link', { name: /^account$/i }));
    expect(await screen.findByRole('heading', { name: /^account$/i })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /change password/i })).toHaveAttribute('href', '/change-password');

    await user.click(screen.getByRole('button', { name: /^logout$/i }));
    await waitFor(() => {
      expect(screen.getByRole('heading', { name: /skip the wait at the wash/i })).toBeInTheDocument();
    });
  });

  it('shows friendly server waking up state on 503 during login', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me' || url === '/api/v1/auth/refresh') {
        return mockJson({ code: 'UNAUTHENTICATED', message: 'No session', fields: {} }, 401);
      }
      return mockJson(
        { code: 'SERVER_WAKING_UP', message: 'Our server is waking up. Please wait a moment and try again.', fields: {} },
        503,
      );
    });

    renderAt('/login');
    await user.type(screen.getByLabelText(/phone or email/i), '9876543210');
    await user.type(screen.getByLabelText(/^password$/i), 'Password123!');
    await user.click(screen.getByRole('button', { name: /^login$/i }));

    expect((await screen.findAllByText(/server is waking up/i)).length).toBeGreaterThanOrEqual(1);
  });
});
