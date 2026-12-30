import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { AuthProvider } from '../auth/AuthContext';
import { OwnerEarningsPage } from '../pages/OwnerEarningsPage';
import { OwnerShopPage } from '../pages/OwnerShopPage';
import { OwnerStaffPage } from '../pages/OwnerStaffPage';
import { AppRoutes } from '../App';

vi.mock('../components/LocationPickerMap', () => ({
  LocationPickerMap: () => <div>Map picker</div>,
}));

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const OWNER_USER = {
  id: 'owner-1',
  name: 'Owner One',
  phone: '9876543210',
  email: 'owner@safora.test',
  role: 'OWNER' as const,
  status: 'ACTIVE' as const,
  mustChangePassword: false,
  privacyAcceptedAt: '2026-12-01T00:00:00Z',
  shopId: 'shop-1',
};

const STAFF_USER = {
  id: 'staff-1',
  name: 'Ravi',
  phone: '9999988888',
  email: null,
  role: 'STAFF' as const,
  status: 'ACTIVE' as const,
  mustChangePassword: false,
  privacyAcceptedAt: null,
  shopId: 'shop-1',
};

const APPROVED_SHOP = {
  id: 'shop-1',
  name: 'Shine Point',
  phone: '9876543210',
  address: '12 MG Road',
  city: 'Pune',
  pinCode: '411001',
  latitude: 18.52,
  longitude: 73.85,
  bays: 3,
  shopType: 'BIKE',
  status: 'APPROVED',
  openState: 'OPEN',
  gstin: null,
  onlineBookingEnabled: true,
  latestRejectionReason: null,
  latestStatusReason: null,
  hours: [{ weekday: 1, opensAt: '09:00', closesAt: '20:00', closed: false }],
};

function renderPage(initialPath: string, element: React.ReactNode) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={[initialPath]}>
        <AuthProvider>
          <Routes>
            <Route path={initialPath} element={element} />
          </Routes>
        </AuthProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe('Owner management pages', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('OwnerShopPage shows 5-item owner nav, re-approval warning, and handles BAY_REDUCTION_CONFLICT', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const method = init?.method ?? 'GET';
        if (url === '/api/v1/users/me') return jsonResponse(OWNER_USER);
        if (url === '/api/v1/shops/mine') return jsonResponse({ items: [APPROVED_SHOP] });
        if (url === '/api/v1/shops/shop-1/manage') {
          return jsonResponse({ ...APPROVED_SHOP, photos: [], services: [] });
        }
        if (url === '/api/v1/shops/shop-1/documents') return jsonResponse({ items: [] });
        if (url === '/api/v1/shops/shop-1' && method === 'PUT') {
          return jsonResponse(
            {
              code: 'BAY_REDUCTION_CONFLICT',
              message: 'Lowering bays would leave current or future bookings without a bay.',
              fields: {},
            },
            409,
          );
        }
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not found', fields: {} }, 404);
      }),
    );

    const user = userEvent.setup();
    renderPage('/partner/shop', <OwnerShopPage />);

    expect(await screen.findByText(/Re-approval notice/i)).toBeInTheDocument();
    const nav = screen.getByRole('navigation', { name: /bottom navigation/i });
    for (const label of ['Queue', 'Shop', 'Staff', 'Earnings', 'Account']) {
      expect(within(nav).getByText(label)).toBeInTheDocument();
    }

    const baysInput = screen.getByLabelText(/Washing bays/i);
    await user.clear(baysInput);
    await user.type(baysInput, '1');
    await user.click(screen.getByRole('button', { name: /Save shop details/i }));

    expect(await screen.findByText(/Lowering bays would leave current or future bookings/i)).toBeInTheDocument();
  });

  it('OwnerStaffPage lists, adds, resets password, and confirms deactivate', async () => {
    const calls: { url: string; method: string; body: unknown }[] = [];
    const staff = [
      {
        userId: 'u-staff-1',
        name: 'Ravi Kumar',
        phone: '9999988888',
        email: null,
        active: true,
        mustChangePassword: true,
        createdAt: '2026-12-01T00:00:00Z',
      },
    ];

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const method = init?.method ?? 'GET';
        const body = init?.body ? JSON.parse(String(init.body)) : undefined;
        calls.push({ url, method, body });

        if (url === '/api/v1/users/me') return jsonResponse(OWNER_USER);
        if (url === '/api/v1/shops/mine') return jsonResponse({ items: [APPROVED_SHOP] });
        if (url === '/api/v1/shops/shop-1/staff' && method === 'GET') {
          return jsonResponse({ items: staff });
        }
        if (url === '/api/v1/shops/shop-1/staff' && method === 'POST') {
          return jsonResponse(
            {
              userId: 'u-staff-2',
              name: 'Meera',
              phone: '9999977777',
              email: null,
              active: true,
              mustChangePassword: true,
              createdAt: '2026-12-30T00:00:00Z',
            },
            201,
          );
        }
        if (url === '/api/v1/shops/shop-1/staff/u-staff-1' && method === 'PATCH') {
          return jsonResponse(staff[0], 200);
        }
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not found', fields: {} }, 404);
      }),
    );

    const user = userEvent.setup();
    renderPage('/partner/staff', <OwnerStaffPage />);

    expect(await screen.findByText('Ravi Kumar')).toBeInTheDocument();
    expect(screen.getByText(/Temp password/i)).toBeInTheDocument();

    // Add staff
    await user.type(screen.getByLabelText(/Full name/i), 'Meera');
    await user.type(screen.getByLabelText(/Phone \(10 digits\)/i), '9999977777');
    await user.type(screen.getByLabelText(/^Temporary password$/i), 'TempPass123!');
    await user.click(screen.getByRole('button', { name: /Add staff account/i }));
    await waitFor(() =>
      expect(calls.some((c) => c.url === '/api/v1/shops/shop-1/staff' && c.method === 'POST')).toBe(true),
    );

    // Reset password
    await user.click(screen.getByRole('button', { name: /Reset password/i }));
    await user.type(screen.getByLabelText(/New temporary password/i), 'NewTemp123!');
    await user.click(screen.getByRole('button', { name: /Save temporary password/i }));
    await waitFor(() =>
      expect(
        calls.some(
          (c) =>
            c.url === '/api/v1/shops/shop-1/staff/u-staff-1' &&
            (c.body as { temporaryPassword?: string }).temporaryPassword === 'NewTemp123!',
        ),
      ).toBe(true),
    );

    // Deactivate asks for confirmation
    await user.click(screen.getByRole('button', { name: /^Deactivate$/i }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Confirm deactivate/i }));
    await waitFor(() =>
      expect(
        calls.some(
          (c) =>
            c.url === '/api/v1/shops/shop-1/staff/u-staff-1' &&
            (c.body as { active?: boolean }).active === false,
        ),
      ).toBe(true),
    );
  });

  it('OwnerEarningsPage displays payment breakdown and ₹0 testing fee status', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/v1/users/me') return jsonResponse(OWNER_USER);
        if (url === '/api/v1/shops/mine') return jsonResponse({ items: [APPROVED_SHOP] });
        if (url.startsWith('/api/v1/shops/shop-1/earnings')) {
          return jsonResponse({
            shopId: 'shop-1',
            from: '2026-12-30',
            to: '2026-12-30',
            totalBookings: 4,
            totalPaise: 120000,
            byPaymentMode: { CASH: 40000, UPI: 60000, CARD: 20000, OTHER: 0 },
          });
        }
        if (url === '/api/v1/shops/shop-1/fees') {
          return jsonResponse({
            onlineBookingEnabled: true,
            currentValidTo: '2027-01-31T18:29:59Z',
            items: [
              {
                id: 'f-1',
                shopId: 'shop-1',
                adminId: 'a-1',
                amountPaise: 0,
                validFrom: '2026-12-01T00:00:00Z',
                validTo: '2027-01-31T18:29:59Z',
                reference: 'PILOT-001',
                note: 'Free testing',
                createdAt: '2026-12-01T00:00:00Z',
              },
            ],
          });
        }
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not found', fields: {} }, 404);
      }),
    );

    renderPage('/partner/earnings', <OwnerEarningsPage />);
    expect(await screen.findByText('₹1,200')).toBeInTheDocument();
    expect(screen.getByText('₹600')).toBeInTheDocument();
    expect(screen.getByText('₹0 (Free testing period)')).toBeInTheDocument();
    expect(screen.getByText(/Online booking active/i)).toBeInTheDocument();
  });

  it('redirects STAFF away from owner-only routes like /partner/staff', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/v1/users/me') return jsonResponse(STAFF_USER);
        if (url === '/api/v1/shops/mine') return jsonResponse({ items: [APPROVED_SHOP] });
        if (url === '/api/v1/shops/shop-1/queue') {
          return jsonResponse({
            shopId: 'shop-1',
            bays: 2,
            openState: 'OPEN',
            onlineBookingEnabled: true,
            requests: [],
            accepted: [],
            waiting: [],
            washing: [],
            done: [],
          });
        }
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not found', fields: {} }, 404);
      }),
    );

    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={qc}>
        <MemoryRouter initialEntries={['/partner/staff']}>
          <AuthProvider>
            <AppRoutes />
          </AuthProvider>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    expect(await screen.findByRole('heading', { name: 'Shine Point' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: /^Staff$/i })).not.toBeInTheDocument();
  });
});
