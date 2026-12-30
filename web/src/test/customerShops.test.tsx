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
import type { ShopDetail, ShopSummary, UserProfile } from '../lib/types';

vi.mock('../components/ShopMap', () => ({
  ShopMap: ({ shops }: { shops: ShopSummary[] }) => (
    <div data-testid="shops-map-mock">Map with {shops.length} shop(s)</div>
  ),
}));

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

const SHOP_SUMMARY: ShopSummary = {
  id: 'shop-1',
  name: 'Blue Wave Wash',
  city: 'Pune',
  pinCode: '411001',
  latitude: 18.5204,
  longitude: 73.8567,
  distanceKm: 1.4,
  shopType: 'BOTH',
  openState: 'OPEN',
  onlineBookingEnabled: true,
  startingPricePaise: 10000,
  waitRangeMin: { min: 10, max: 20 },
  frontPhotoUrl: null,
};

const SHOP_DETAIL: ShopDetail = {
  id: 'shop-1',
  name: 'Blue Wave Wash',
  phone: '9123456789',
  address: '12 MG Road',
  city: 'Pune',
  pinCode: '411001',
  latitude: 18.5204,
  longitude: 73.8567,
  bays: 2,
  shopType: 'BOTH',
  status: 'APPROVED',
  openState: 'OPEN',
  onlineBookingEnabled: true,
  gstin: null,
  hours: [{ weekday: 1, opensAt: '09:00', closesAt: '20:00', closed: false }],
  photos: [],
  waitRangeMin: { min: 10, max: 20 },
  services: [
    {
      id: 'svc-1',
      name: 'Foam Wash',
      type: 'CAR_NORMAL',
      description: 'Exterior foam wash',
      active: true,
      prices: [{ id: 'p-1', vehicleType: 'HATCHBACK', pricePaise: 25000, durationMin: 30 }],
    },
    {
      id: 'svc-custom',
      name: 'Ceramic Coat',
      type: 'CUSTOM',
      description: 'Hand-applied polish',
      active: true,
      prices: [{ id: 'p-2', vehicleType: 'HATCHBACK', pricePaise: 60000, durationMin: 60 }],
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

describe('Customer shop list, map, and details', () => {
  beforeEach(() => {
    resetApiClientForTests();
    resetServerStatusForTests();
    document.cookie = 'XSRF-TOKEN=test-csrf; path=/';
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('sends q for area search, pinCode for 6-digit PIN, supports sort and List/Map switch', async () => {
    const user = userEvent.setup();
    const calls: string[] = [];

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      calls.push(url);
      if (url === '/api/v1/users/me') return mockJson(CUSTOMER);
      if (url.startsWith('/api/v1/shops?')) {
        return mockJson({ items: [SHOP_SUMMARY], page: 0, size: 50, totalElements: 1, totalPages: 1 });
      }
      return mockJson({}, 404);
    });

    renderAt('/app');
    expect(await screen.findByText('Blue Wave Wash')).toBeInTheDocument();
    expect(screen.getByText('₹100')).toBeInTheDocument();

    // Area text -> q=
    await user.type(screen.getByLabelText(/search by area/i), 'MG Road');
    await user.click(screen.getByRole('button', { name: /^search$/i }));
    await waitFor(() => {
      expect(calls.some((u) => u.includes('q=MG+Road') || u.includes('q=MG%20Road'))).toBe(true);
    });

    // 6-digit PIN -> pinCode=
    await user.clear(screen.getByLabelText(/search by area/i));
    await user.type(screen.getByLabelText(/search by area/i), '411001');
    await user.click(screen.getByRole('button', { name: /^search$/i }));
    await waitFor(() => {
      expect(calls.some((u) => u.includes('pinCode=411001'))).toBe(true);
    });

    // Sort chip
    await user.click(screen.getByRole('button', { name: /shortest wait/i }));
    await waitFor(() => {
      expect(calls.some((u) => u.includes('sort=shortest_wait'))).toBe(true);
    });

    // Switch List -> Map
    await user.click(screen.getByRole('button', { name: /^map$/i }));
    expect(await screen.findByTestId('shops-map-mock')).toHaveTextContent('Map with 1 shop(s)');
  });

  it('shows shop details including custom service, call, directions, and disables booking when BUSY', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/v1/users/me') return mockJson(CUSTOMER);
      if (url === '/api/v1/shops/shop-1') return mockJson({ ...SHOP_DETAIL, openState: 'BUSY' });
      if (url === '/api/v1/vehicles') return mockJson({ items: [] });
      return mockJson({}, 404);
    });

    renderAt('/app/shops/shop-1');
    expect(await screen.findByRole('heading', { name: /blue wave wash/i })).toBeInTheDocument();
    expect(screen.getByText('Ceramic Coat')).toBeInTheDocument();
    expect(screen.getByText('Custom service')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /call shop/i })).toHaveAttribute('href', 'tel:9123456789');
    expect(screen.getByRole('link', { name: /directions/i })).toHaveAttribute(
      'href',
      expect.stringContaining('destination=18.5204%2C73.8567'),
    );
    expect(screen.getByText(/online booking unavailable/i)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /confirm booking/i })).not.toBeInTheDocument();
  });
});
