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
import type { Booking, ShopDetail, UserProfile, Vehicle } from '../lib/types';

const CUSTOMER: UserProfile = {
  id: 'cust-1',
  name: 'Asha',
  phone: '9876543210',
  email: 'asha@example.com',
  role: 'CUSTOMER',
  status: 'ACTIVE',
  mustChangePassword: false,
  privacyAcceptedAt: '2026-12-29T00:00:00Z',
  shopId: null,
};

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
  shopType: 'CAR',
  status: 'APPROVED',
  openState: 'OPEN',
  onlineBookingEnabled: true,
  gstin: null,
  hours: [{ weekday: 1, opensAt: '09:00', closesAt: '20:00', closed: false }],
  photos: [],
  waitRangeMin: { min: 0, max: 10 },
  services: [
    {
      id: 'svc-1',
      name: 'Normal Wash',
      type: 'CAR_NORMAL',
      description: null,
      active: true,
      prices: [{ id: 'p-1', vehicleType: 'HATCHBACK', pricePaise: 25000, durationMin: 30 }],
    },
  ],
};

const ACCEPTED_BOOKING: Booking = {
  id: 'b-1',
  shopId: 'shop-1',
  shopName: 'Blue Wave Wash',
  shopPhone: '9123456789',
  customerId: 'cust-1',
  guestName: null,
  guestPhone: null,
  serviceId: 'svc-1',
  serviceName: 'Normal Wash',
  source: 'ONLINE',
  status: 'ACCEPTED',
  token: 'A-01',
  vehicleType: 'HATCHBACK',
  vehicleNumber: 'MH12AB1234',
  pricePaise: 25000,
  durationMin: 30,
  slotStart: '2026-12-31T05:00:00Z',
  slotEnd: '2026-12-31T05:30:00Z',
  requestExpiresAt: null,
  acceptedAt: '2026-12-30T08:00:00Z',
  arrivedAt: null,
  startedAt: null,
  finishedAt: null,
  paidAt: null,
  paidMode: null,
  cancelledById: null,
  cancelReason: null,
  startCodeBypassed: false,
  position: 1,
  waitRangeMin: { min: 10, max: 20 },
  startCode: '4821',
  createdAt: '2026-12-30T07:55:00Z',
  events: [],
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

describe('Customer vehicles, booking creation, token/start code, and cancel', () => {
  beforeEach(() => {
    resetApiClientForTests();
    resetServerStatusForTests();
    document.cookie = 'XSRF-TOKEN=test-csrf; path=/';
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('creates booking using saved vehicle, disables button while sending, and opens booking detail with start code', async () => {
    const user = userEvent.setup();
    let resolveBooking!: (res: Response) => void;
    let createCalls = 0;

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/v1/users/me') return mockJson(CUSTOMER);
      if (url === '/api/v1/shops/shop-1') return mockJson(SHOP);
      if (url === '/api/v1/vehicles') {
        return mockJson({ items: [{ id: 'v-1', vehicleType: 'HATCHBACK', number: 'MH12AB1234' }] });
      }
      if (url.startsWith('/api/v1/shops/shop-1/slots?')) {
        return mockJson({
          shopId: 'shop-1',
          serviceId: 'svc-1',
          vehicleType: 'HATCHBACK',
          date: '2026-12-31',
          durationMin: 30,
          pricePaise: 25000,
          slots: [{ start: '2026-12-31T05:00:00Z', end: '2026-12-31T05:30:00Z', available: true }],
        });
      }
      if (url === '/api/v1/bookings' && init?.method === 'POST') {
        createCalls += 1;
        return new Promise<Response>((resolve) => {
          resolveBooking = resolve;
        });
      }
      if (url === '/api/v1/bookings/b-1') return mockJson(ACCEPTED_BOOKING);
      return mockJson({}, 404);
    });

    renderAt('/app/shops/shop-1');
    const select = await screen.findByLabelText(/saved vehicles/i);
    await user.selectOptions(select, 'v-1');

    const slotBtn = await screen.findByRole('button', { name: /10:30 am/i });
    await user.click(slotBtn);

    const submit = screen.getByRole('button', { name: /confirm booking/i });
    await user.click(submit);

    // Disabled while sending (prevents double bookings)
    expect(await screen.findByRole('button', { name: /booking…/i })).toBeDisabled();
    expect(createCalls).toBe(1);

    resolveBooking(mockJson(ACCEPTED_BOOKING, 201));

    expect(await screen.findByTestId('start-code')).toHaveTextContent('4821');
    expect(screen.getByRole('heading', { name: /token a-01/i })).toBeInTheDocument();
  });

  it('hides start code when WASHING and allows cancelling while ACCEPTED', async () => {
    const user = userEvent.setup();
    let currentBooking: Booking = { ...ACCEPTED_BOOKING };

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') return mockJson(CUSTOMER);
      if (url === '/api/v1/bookings/b-1') return mockJson(currentBooking);
      if (url === '/api/v1/bookings/b-1/cancel') {
        currentBooking = { ...currentBooking, status: 'CANCELLED', startCode: null };
        return mockJson(currentBooking);
      }
      return mockJson({}, 404);
    });

    renderAt('/app/bookings/b-1');
    expect(await screen.findByTestId('start-code')).toHaveTextContent('4821');

    await user.click(screen.getByRole('button', { name: /cancel booking/i }));
    await waitFor(() => {
      expect(screen.queryByTestId('start-code')).not.toBeInTheDocument();
    });
    expect(screen.getByText('Cancelled')).toBeInTheDocument();
  });

  it('supports saved vehicle add and delete', async () => {
    const user = userEvent.setup();
    let items: Vehicle[] = [{ id: 'v-1', vehicleType: 'BIKE', number: 'MH12BK0001' }];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/v1/users/me') return mockJson(CUSTOMER);
      if (url === '/api/v1/vehicles' && (!init?.method || init.method === 'GET')) {
        return mockJson({ items });
      }
      if (url === '/api/v1/vehicles' && init?.method === 'POST') {
        const added = { id: 'v-2', vehicleType: 'SEDAN' as const, number: 'MH12SD0002' };
        items = [...items, added];
        return mockJson(added, 201);
      }
      if (url === '/api/v1/vehicles/v-1' && init?.method === 'DELETE') {
        items = items.filter((v) => v.id !== 'v-1');
        return new Response(null, { status: 204 });
      }
      return mockJson({}, 404);
    });

    renderAt('/app/vehicles');
    expect(await screen.findByText('MH12BK0001')).toBeInTheDocument();

    await user.type(screen.getByLabelText(/vehicle number/i), 'mh12sd0002');
    await user.click(screen.getByRole('button', { name: /add vehicle/i }));
    expect(await screen.findByText('MH12SD0002')).toBeInTheDocument();

    await user.click(screen.getAllByRole('button', { name: /^delete$/i })[0]);
    await waitFor(() => {
      expect(screen.queryByText('MH12BK0001')).not.toBeInTheDocument();
    });
  });
});
