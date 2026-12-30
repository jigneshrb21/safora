import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MotionConfig } from 'framer-motion';
import { AuthProvider } from '../auth/AuthContext';
import { AppRoutes } from '../App';
import { resetApiClientForTests } from '../lib/apiClient';
import { resetServerStatusForTests } from '../lib/serverStatus';
import type { PublicTracking, ShopDetail } from '../lib/types';

const SHOP: ShopDetail = {
  id: 'shop-1',
  name: 'Blue Wave Wash',
  phone: '9123456789',
  address: '12 MG Road',
  city: 'Pune',
  pinCode: '411001',
  latitude: 18.52,
  longitude: 73.85,
  bays: 2,
  shopType: 'BIKE',
  status: 'APPROVED',
  openState: 'BUSY',
  onlineBookingEnabled: false,
  gstin: null,
  hours: [],
  photos: [],
  waitRangeMin: { min: 10, max: 20 },
  services: [
    {
      id: 'svc-bike',
      name: 'Bike Wash',
      type: 'BIKE_WASH',
      description: null,
      active: true,
      prices: [{ id: 'p-1', vehicleType: 'BIKE', pricePaise: 8000, durationMin: 15 }],
    },
  ],
};

function mockJson(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function renderAt(route: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <MotionConfig reducedMotion="user">
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[route]}>
          <AuthProvider>
            <AppRoutes />
          </AuthProvider>
        </MemoryRouter>
      </QueryClientProvider>
    </MotionConfig>,
  );
}

describe('Public QR walk-in and tracking pages (no login)', () => {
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

  it('submits QR walk-in without login, redirects to tracking link, shows start code, and allows cancel', async () => {
    const user = userEvent.setup();
    let tracking: PublicTracking = {
      status: 'ACCEPTED',
      token: 'W-02',
      startCode: '9142',
      vehicleType: 'BIKE',
      vehicleNumber: 'MH12XY9876',
      pricePaise: 8000,
      durationMin: 15,
      position: 1,
      waitRangeMin: { min: 0, max: 10 },
      shopName: 'Blue Wave Wash',
      shopPhone: '9123456789',
      requestExpiresAt: null,
    };

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') {
        return mockJson({ code: 'UNAUTHENTICATED', message: 'Not signed in', fields: {} }, 401);
      }
      if (url === '/api/v1/shops/shop-1') return mockJson(SHOP);
      if (url === '/api/v1/public/shops/shop-1/walk-ins') {
        return mockJson(
          {
            id: 'qr-1',
            status: 'REQUESTED',
            trackingToken: 'tok-secret-1',
            trackingUrl: 'https://safora.test/track/tok-secret-1',
            pricePaise: 8000,
            durationMin: 15,
            requestExpiresAt: '2026-12-30T10:00:00Z',
          },
          201,
        );
      }
      if (url === '/api/v1/public/bookings/tok-secret-1') return mockJson(tracking);
      if (url === '/api/v1/public/bookings/tok-secret-1/cancel') {
        tracking = { ...tracking, status: 'CANCELLED', startCode: null };
        return mockJson({ status: 'CANCELLED' });
      }
      return mockJson({}, 404);
    });

    renderAt('/walk-in/shop-1');
    expect(await screen.findByRole('heading', { name: /blue wave wash/i })).toBeInTheDocument();

    await user.type(screen.getByLabelText(/vehicle number/i), 'mh12xy9876');
    await user.type(screen.getByLabelText(/mobile number/i), '9876500000');
    await user.click(screen.getByRole('button', { name: /request walk-in token/i }));

    expect(await screen.findByTestId('public-start-code')).toHaveTextContent('9142');
    expect(screen.getByRole('heading', { name: /token w-02/i })).toBeInTheDocument();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    await user.click(screen.getByRole('button', { name: /cancel walk-in/i }));
    await waitFor(() => {
      expect(screen.queryByTestId('public-start-code')).not.toBeInTheDocument();
    });
    expect(screen.getByText('Cancelled')).toBeInTheDocument();
  });

  it('shows 409 pending request error on QR walk-in', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') {
        return mockJson({ code: 'UNAUTHENTICATED', message: 'Not signed in', fields: {} }, 401);
      }
      if (url === '/api/v1/shops/shop-1') return mockJson(SHOP);
      if (url === '/api/v1/public/shops/shop-1/walk-ins') {
        return mockJson(
          { code: 'PENDING_REQUEST_EXISTS', message: 'You already have a pending request.', fields: {} },
          409,
        );
      }
      return mockJson({}, 404);
    });

    renderAt('/walk-in/shop-1');
    await screen.findByRole('heading', { name: /blue wave wash/i });
    await user.type(screen.getByLabelText(/vehicle number/i), 'MH12XY9876');
    await user.type(screen.getByLabelText(/mobile number/i), '9876500000');
    await user.click(screen.getByRole('button', { name: /request walk-in token/i }));

    expect(await screen.findByText(/already have a pending request/i)).toBeInTheDocument();
  });
});
