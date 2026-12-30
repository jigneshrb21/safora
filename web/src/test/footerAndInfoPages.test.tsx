import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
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

function mockJson(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('Site footer and public policy/support pages', () => {
  beforeEach(() => {
    resetApiClientForTests();
    resetServerStatusForTests();
    document.cookie = 'XSRF-TOKEN=test-csrf; path=/';
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('shows the deep-navy footer with links and dynamic year on every public route', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      mockJson({ code: 'UNAUTHENTICATED', message: 'Not signed in', fields: {} }, 401),
    );
    const year = new Date().getFullYear();

    for (const route of ['/', '/login', '/signup', '/support', '/privacy', '/terms', '/refund-policy', '/unknown']) {
      const { unmount } = renderAt(route);
      const footer = await screen.findByRole('contentinfo');
      expect(footer).toHaveClass('bg-[#14324a]');
      expect(within(footer).getByText(`Safora © ${year} · Care for every ride`)).toBeInTheDocument();

      const nav = within(footer).getByRole('navigation', { name: /footer navigation/i });
      for (const [label, href] of [
        ['Support & Help', '/support'],
        ['Privacy Policy', '/privacy'],
        ['Terms & Conditions', '/terms'],
        ['Refund Policy', '/refund-policy'],
      ] as const) {
        const link = within(nav).getByRole('link', { name: label });
        expect(link).toHaveAttribute('href', href);
        expect(link).toHaveClass('min-h-[44px]');
      }
      unmount();
    }
  });

  it('does not show the public footer inside the logged-in AppShell', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      if (String(input) === '/api/v1/users/me') {
        return mockJson(CUSTOMER_USER);
      }
      return mockJson({}, 404);
    });

    renderAt('/app');
    expect(await screen.findByRole('heading', { name: /your safora account/i })).toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: /footer navigation/i })).not.toBeInTheDocument();
    expect(screen.getByRole('navigation', { name: /bottom navigation/i })).toBeInTheDocument();
  });

  it('renders Support page with tel and mailto links from config', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      mockJson({ code: 'UNAUTHENTICATED', message: 'Not signed in', fields: {} }, 401),
    );

    renderAt('/support');
    expect(await screen.findByRole('heading', { name: /support & help/i })).toBeInTheDocument();
    expect(screen.queryByText(/contact details coming soon/i)).not.toBeInTheDocument();

    const phoneLink = screen.getByRole('link', { name: '9322249207' });
    expect(phoneLink).toHaveAttribute('href', 'tel:+919322249207');
    expect(phoneLink).toHaveClass('min-h-[44px]');

    const emailLink = screen.getByRole('link', { name: 'saforaofficial01@gmail.com' });
    expect(emailLink).toHaveAttribute('href', 'mailto:saforaofficial01@gmail.com');
    expect(emailLink).toHaveClass('min-h-[44px]');
  });

  it('marks legal pages Draft for testing and reuses privacy notice & direct-pay refund facts', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      mockJson({ code: 'UNAUTHENTICATED', message: 'Not signed in', fields: {} }, 401),
    );

    const privacy = renderAt('/privacy');
    expect(await screen.findByRole('heading', { name: /privacy policy/i })).toBeInTheDocument();
    expect(screen.getByText('Draft for testing')).toBeInTheDocument();
    expect(screen.getByText(/Aadhaar numbers are not collected/i)).toBeInTheDocument();
    privacy.unmount();

    const terms = renderAt('/terms');
    expect(await screen.findByRole('heading', { name: /terms & conditions/i })).toBeInTheDocument();
    expect(screen.getByText('Draft for testing')).toBeInTheDocument();
    expect(screen.getByText(/no online payment/i)).toBeInTheDocument();
    terms.unmount();

    renderAt('/refund-policy');
    expect(await screen.findByRole('heading', { name: /refund policy/i })).toBeInTheDocument();
    expect(screen.getByText('Draft for testing')).toBeInTheDocument();
    expect(screen.getByText(/settled directly between the customer and the wash shop/i)).toBeInTheDocument();
  });
});
