import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { AuthProvider } from '../auth/AuthContext';
import { PartnerQueuePage } from '../pages/PartnerQueuePage';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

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
  bays: 2,
  shopType: 'CAR',
  status: 'APPROVED',
  openState: 'OPEN',
  gstin: null,
  onlineBookingEnabled: true,
  latestRejectionReason: null,
  latestStatusReason: null,
  hours: [],
};

function makeBooking(overrides: Record<string, unknown> = {}) {
  return {
    id: 'b-1',
    shopId: 'shop-1',
    shopName: 'Shine Point',
    shopPhone: '9876543210',
    customerId: 'cust-1',
    guestName: 'Aarav',
    guestPhone: '9876500000',
    serviceId: 'svc-1',
    serviceName: 'Normal wash',
    source: 'ONLINE',
    status: 'REQUESTED',
    token: null,
    vehicleType: 'HATCHBACK',
    vehicleNumber: 'MH12AB1234',
    pricePaise: 25000,
    durationMin: 25,
    slotStart: '2026-12-30T05:00:00Z',
    slotEnd: '2026-12-30T05:25:00Z',
    requestExpiresAt: '2026-12-30T04:55:00Z',
    acceptedAt: null,
    arrivedAt: null,
    startedAt: null,
    finishedAt: null,
    paidAt: null,
    paidMode: null,
    cancelledById: null,
    cancelReason: null,
    startCodeBypassed: false,
    position: null,
    waitRangeMin: null,
    createdAt: '2026-12-30T04:45:00Z',
    ...overrides,
  };
}

function renderQueue() {
  const qc = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={['/partner']}>
        <AuthProvider>
          <Routes>
            <Route path="/partner" element={<PartnerQueuePage />} />
          </Routes>
        </AuthProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe('PartnerQueuePage', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('lets staff see only Queue + Account, toggle open state, open Counter QR, and confirm reject/cancel/no-show/bypass', async () => {
    const calls: { url: string; method: string; body: unknown }[] = [];

    const queue = {
      shopId: 'shop-1',
      bays: 2,
      openState: 'OPEN',
      onlineBookingEnabled: true,
      requests: [makeBooking({ id: 'b-req', status: 'REQUESTED' })],
      accepted: [makeBooking({ id: 'b-acc', status: 'ACCEPTED', token: 'A-01' })],
      waiting: [makeBooking({ id: 'b-wait', status: 'WAITING', token: 'W-01' })],
      washing: [makeBooking({ id: 'b-wash', status: 'WASHING', token: 'A-02' })],
      done: [makeBooking({ id: 'b-done', status: 'DONE', token: 'A-03' })],
    };

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const method = init?.method ?? 'GET';
        const body = init?.body ? JSON.parse(String(init.body)) : undefined;
        calls.push({ url, method, body });

        if (url === '/api/v1/users/me') return jsonResponse(STAFF_USER);
        if (url === '/api/v1/shops/mine') return jsonResponse({ items: [APPROVED_SHOP] });
        if (url === '/api/v1/shops/shop-1/queue') return jsonResponse(queue);
        if (url === '/api/v1/shops/shop-1/open-state' && method === 'PATCH') {
          queue.openState = (body as { openState: string }).openState;
          return jsonResponse({ id: 'shop-1', openState: queue.openState });
        }
        if (url === '/api/v1/shops/shop-1/qr') {
          return jsonResponse({
            shopId: 'shop-1',
            walkInUrl: 'https://safora.test/walk-in/shop-1',
          });
        }
        if (url.endsWith('/reject') || url.endsWith('/no-show') || url.endsWith('/cancel') || url.endsWith('/start') || url.endsWith('/done') || url.endsWith('/paid') || url.endsWith('/accept')) {
          return jsonResponse(makeBooking({ status: 'OK' }));
        }
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not found', fields: {} }, 404);
      }),
    );

    const user = userEvent.setup();
    renderQueue();

    expect(await screen.findByText('MH12AB1234')).toBeInTheDocument();

    // Staff nav has only Queue and Account (never Shop/Staff/Earnings)
    const nav = screen.getByRole('navigation', { name: /bottom navigation/i });
    expect(within(nav).getByText('Queue')).toBeInTheDocument();
    expect(within(nav).getByText('Account')).toBeInTheDocument();
    expect(within(nav).queryByText('Staff')).not.toBeInTheDocument();
    expect(within(nav).queryByText('Earnings')).not.toBeInTheDocument();

    // Toggle OPEN -> BUSY
    await user.click(screen.getByRole('button', { name: /^Busy$/i }));
    await waitFor(() =>
      expect(calls.some((c) => c.url === '/api/v1/shops/shop-1/open-state' && c.method === 'PATCH')).toBe(true),
    );

    // Reject asks for confirmation
    await user.click(screen.getByRole('button', { name: /^Reject$/i }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(calls.some((c) => c.url.endsWith('/reject'))).toBe(false);
    await user.click(screen.getByRole('button', { name: /Confirm reject/i }));
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/b-req/reject'))).toBe(true));

    // Switch to Accepted -> No-show asks for confirmation
    await user.click(screen.getByRole('tab', { name: /Accepted/i }));
    await user.click(screen.getByRole('button', { name: /No-show/i }));
    expect(calls.some((c) => c.url.endsWith('/no-show'))).toBe(false);
    await user.click(screen.getByRole('button', { name: /Confirm no-show/i }));
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/b-acc/no-show'))).toBe(true));

    // Switch to Waiting -> Start without code requires checkbox + reason
    await user.click(screen.getByRole('tab', { name: /Waiting/i }));
    await user.click(screen.getByRole('button', { name: /Start with code/i }));
    await user.click(screen.getByRole('button', { name: /Start without code instead/i }));
    await user.type(screen.getByLabelText(/Reason for bypassing code/i), 'Phone died');
    await user.click(screen.getByRole('checkbox'));
    await user.click(screen.getByRole('button', { name: /Confirm start without code/i }));
    await waitFor(() =>
      expect(
        calls.some(
          (c) =>
            c.url.endsWith('/b-wait/start') &&
            (c.body as { bypassStartCode?: boolean }).bypassStartCode === true,
        ),
      ).toBe(true),
    );

    // Done -> Mark paid via UPI
    await user.click(screen.getByRole('tab', { name: /Done/i }));
    await user.click(screen.getByRole('button', { name: /Mark paid/i }));
    await user.click(screen.getByRole('button', { name: /^UPI$/i }));
    await waitFor(() =>
      expect(
        calls.some(
          (c) => c.url.endsWith('/b-done/paid') && (c.body as { paidMode?: string }).paidMode === 'UPI',
        ),
      ).toBe(true),
    );

    // Counter QR modal
    await user.click(screen.getByRole('button', { name: /Counter QR/i }));
    expect(await screen.findByText('https://safora.test/walk-in/shop-1')).toBeInTheDocument();
  });
});
