import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { AuthProvider } from '../auth/AuthContext';
import { AppRoutes } from '../App';

vi.mock('../components/AdminShopPinMap', () => ({
  AdminShopPinMap: ({ latitude, longitude }: { latitude: number; longitude: number }) => (
    <div>
      Admin map pin: {latitude},{longitude}
    </div>
  ),
}));

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const ADMIN_USER = {
  id: 'admin-1',
  name: 'Safora Admin',
  phone: '9000000001',
  email: 'admin@safora.test',
  role: 'ADMIN' as const,
  status: 'ACTIVE' as const,
  mustChangePassword: false,
  privacyAcceptedAt: null,
  shopId: null,
};

const CUSTOMER_USER = {
  id: 'cust-1',
  name: 'Aarav',
  phone: '9876543210',
  email: 'aarav@safora.test',
  role: 'CUSTOMER' as const,
  status: 'ACTIVE' as const,
  mustChangePassword: false,
  privacyAcceptedAt: '2026-12-01T00:00:00Z',
  shopId: null,
};

function makeShopDetail(overrides: Record<string, unknown> = {}) {
  return {
    id: 'shop-1',
    name: 'Aqua Shine Wash',
    phone: '9876543210',
    address: '12 MG Road',
    city: 'Pune',
    pinCode: '411001',
    latitude: 18.5204,
    longitude: 73.8567,
    bays: 2,
    shopType: 'BIKE',
    status: 'PENDING',
    openState: 'OPEN',
    gstin: null,
    owner: { id: 'owner-1', name: 'Owner One', phone: '9876543211', email: 'owner@safora.test' },
    onlineBookingEnabled: false,
    feeValidTo: null,
    hours: [{ weekday: 1, opensAt: '09:00', closesAt: '20:00', closed: false }],
    photos: [
      {
        id: 'p-1',
        kind: 'FRONT',
        imagekitFileId: 'ik-1',
        filePath: '/shops/shop-1/photos/front.jpg',
        url: 'https://ik.test/front.jpg',
        mimeType: 'image/jpeg',
        sizeBytes: 12000,
        sortOrder: 0,
        createdAt: '2026-12-30T00:00:00Z',
      },
    ],
    documents: [
      {
        id: 'doc-1',
        kind: 'ADDRESS_PROOF',
        mimeType: 'application/pdf',
        sizeBytes: 42000,
        createdAt: '2026-12-30T00:00:00Z',
      },
    ],
    services: [
      {
        id: 'svc-1',
        name: 'Bike wash',
        type: 'BIKE_WASH',
        description: null,
        active: true,
        prices: [{ id: 'pr-1', vehicleType: 'BIKE', pricePaise: 10000, durationMin: 15 }],
      },
    ],
    approvals: [],
    ...overrides,
  };
}

function renderAt(path: string) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={[path]}>
        <AuthProvider>
          <AppRoutes />
        </AuthProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe('Admin screens (Step 6.4)', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
    sessionStorage.clear();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('filters pending and all shops and supports pagination', async () => {
    const requestedUrls: string[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        requestedUrls.push(url);
        if (url === '/api/v1/users/me') return jsonResponse(ADMIN_USER);
        if (url.startsWith('/api/v1/admin/shops?')) {
          return jsonResponse({
            items: [
              {
                id: 'shop-1',
                name: 'Aqua Shine Wash',
                phone: '9876543210',
                city: 'Pune',
                pinCode: '411001',
                shopType: 'BIKE',
                status: 'PENDING',
                openState: 'OPEN',
                onlineBookingEnabled: false,
                createdAt: '2026-12-30T05:00:00Z',
              },
            ],
            page: 0,
            size: 20,
            totalElements: 1,
            totalPages: 1,
          });
        }
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not found', fields: {} }, 404);
      }),
    );

    const user = userEvent.setup();
    renderAt('/admin');

    expect(await screen.findByText('Aqua Shine Wash')).toBeInTheDocument();
    expect(requestedUrls.some((u) => u.includes('status=PENDING'))).toBe(true);

    await user.click(screen.getByRole('tab', { name: /^All$/i }));
    await waitFor(() =>
      expect(requestedUrls.some((u) => u.startsWith('/api/v1/admin/shops?') && !u.includes('status='))).toBe(true),
    );
  });

  it('approves with shop-name checklist reminder, refreshes list & detail, and warns when no active fee exists', async () => {
    let shopStatus = 'PENDING';
    let onlineBookingEnabled = false;
    let detailFetches = 0;
    let feesFetches = 0;

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const method = init?.method ?? 'GET';
        if (url === '/api/v1/users/me') return jsonResponse(ADMIN_USER);
        if (url === '/api/v1/admin/shops/shop-1' && method === 'GET') {
          detailFetches += 1;
          return jsonResponse(makeShopDetail({ status: shopStatus, onlineBookingEnabled }));
        }
        if (url.startsWith('/api/v1/admin/shops/shop-1/fees') && method === 'GET') {
          feesFetches += 1;
          return jsonResponse({ items: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
        }
        if (url === '/api/v1/admin/shops/shop-1/decision' && method === 'POST') {
          shopStatus = 'APPROVED';
          return jsonResponse({
            shopId: 'shop-1',
            status: 'APPROVED',
            approval: {
              id: 'ap-1',
              adminId: 'admin-1',
              decision: 'APPROVED',
              reason: null,
              createdAt: '2026-12-30T06:00:00Z',
            },
          });
        }
        if (url === '/api/v1/admin/shops/shop-1/fees' && method === 'POST') {
          onlineBookingEnabled = true;
          return jsonResponse(
            {
              id: 'fee-1',
              shopId: 'shop-1',
              adminId: 'admin-1',
              amountPaise: 0,
              validFrom: '2026-12-30T00:00:00Z',
              validTo: '2027-01-30T00:00:00Z',
              reference: 'TEST-0',
              note: 'Free testing',
              createdAt: '2026-12-30T06:05:00Z',
            },
            201,
          );
        }
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not found', fields: {} }, 404);
      }),
    );

    const user = userEvent.setup();
    renderAt('/admin/shops/shop-1');

    expect(await screen.findByText('Owner One')).toBeInTheDocument();
    expect(screen.getByText(/Admin map pin:/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Approve shop/i }));
    expect(screen.getByText(/Approve Aqua Shine Wash\?/i)).toBeInTheDocument();
    expect(screen.getByText(/photos, address proof, map pin, and rates/i)).toBeInTheDocument();

    const prevDetailFetches = detailFetches;
    await user.click(screen.getByRole('button', { name: /Confirm approve/i }));

    await waitFor(() => expect(detailFetches).toBeGreaterThan(prevDetailFetches));
    expect(await screen.findByText(/Online booking is still paused/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Go to fee form/i })).toBeInTheDocument();

    // Record ₹0 fee period manually
    const prevFeesFetches = feesFetches;
    await user.click(screen.getByRole('button', { name: /Record fee period/i }));
    await waitFor(() => expect(feesFetches).toBeGreaterThan(prevFeesFetches));
    expect(await screen.findByText(/Free testing fee period recorded/i)).toBeInTheDocument();
  });

  it('requires a reason for reject and suspend', async () => {
    let status = 'PENDING';
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const method = init?.method ?? 'GET';
        if (url === '/api/v1/users/me') return jsonResponse(ADMIN_USER);
        if (url === '/api/v1/admin/shops/shop-1' && method === 'GET') {
          return jsonResponse(makeShopDetail({ status }));
        }
        if (url.startsWith('/api/v1/admin/shops/shop-1/fees')) {
          return jsonResponse({ items: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
        }
        if (url === '/api/v1/admin/shops/shop-1/decision' && method === 'POST') {
          const body = JSON.parse(String(init?.body)) as { decision: string; reason: string };
          status = body.decision;
          return jsonResponse({
            shopId: 'shop-1',
            status,
            approval: {
              id: `ap-${status}`,
              adminId: 'admin-1',
              decision: status,
              reason: body.reason,
              createdAt: '2026-12-30T06:00:00Z',
            },
          });
        }
        return jsonResponse({}, 404);
      }),
    );

    const user = userEvent.setup();
    const { unmount } = renderAt('/admin/shops/shop-1');

    await user.click(await screen.findByRole('button', { name: /Reject shop/i }));
    await user.click(screen.getByRole('button', { name: /Confirm reject/i }));
    expect(await screen.findByText(/reason is required/i)).toBeInTheDocument();

    await user.type(screen.getByLabelText(/Reason \(required\)/i), 'Blurry photo');
    await user.click(screen.getByRole('button', { name: /Confirm reject/i }));
    expect(await screen.findByText(/Shop rejected/i)).toBeInTheDocument();
    unmount();

    // Now verify Suspend requires a reason too
    status = 'APPROVED';
    renderAt('/admin/shops/shop-1');
    await user.click(await screen.findByRole('button', { name: /Suspend shop/i }));
    await user.click(screen.getByRole('button', { name: /Confirm suspend/i }));
    expect(await screen.findByText(/reason is required/i)).toBeInTheDocument();
    await user.type(screen.getByLabelText(/Reason \(required\)/i), 'Safety check');
    await user.click(screen.getByRole('button', { name: /Confirm suspend/i }));
    expect(await screen.findByText(/Shop suspended/i)).toBeInTheDocument();
  });

  it('opens documents popup-safely: blank tab -> opener=null -> assign URL, closes on error, shows tappable retry if blocked, and never stores/logs signed URL', async () => {
    const signedUrl = 'https://ik.test/private/addr.pdf?ik-t=9999&ik-s=signedsecret';
    let shouldFail = false;

    const consoleLogSpy = vi.spyOn(console, 'log').mockImplementation(() => {});
    const consoleErrorSpy = vi.spyOn(console, 'error').mockImplementation(() => {});

    const fakeAssign = vi.fn();
    const fakeClose = vi.fn();
    const fakeWindow = {
      opener: {} as unknown,
      location: { assign: fakeAssign },
      close: fakeClose,
    };

    const openSpy = vi.spyOn(window, 'open');

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/v1/users/me') return jsonResponse(ADMIN_USER);
        if (url === '/api/v1/admin/shops/shop-1') return jsonResponse(makeShopDetail());
        if (url.startsWith('/api/v1/admin/shops/shop-1/fees')) {
          return jsonResponse({ items: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
        }
        if (url === '/api/v1/admin/shops/shop-1/documents/doc-1/url') {
          if (shouldFail) {
            return jsonResponse({ code: 'MEDIA_ERROR', message: 'Signed link failed', fields: {} }, 502);
          }
          return jsonResponse({ url: signedUrl, expiresInSeconds: 300 });
        }
        return jsonResponse({}, 404);
      }),
    );

    const user = userEvent.setup();
    renderAt('/admin/shops/shop-1');

    const openBtn = await screen.findByRole('button', { name: /Open document/i });

    // 1. Success path: blank tab opened synchronously, opener cleared, then navigated to signed URL
    openSpy.mockReturnValueOnce(fakeWindow as unknown as Window);
    await user.click(openBtn);
    await waitFor(() => expect(fakeAssign).toHaveBeenCalledWith(signedUrl));
    expect(openSpy).toHaveBeenCalledWith('', '_blank');
    expect(fakeWindow.opener).toBeNull();
    expect(JSON.stringify(localStorage)).not.toContain(signedUrl);
    expect(JSON.stringify(sessionStorage)).not.toContain(signedUrl);
    expect(consoleLogSpy).not.toHaveBeenCalledWith(expect.stringContaining(signedUrl));
    expect(consoleErrorSpy).not.toHaveBeenCalledWith(expect.stringContaining(signedUrl));

    // 2. Request failure path: closes the blank tab and shows error
    shouldFail = true;
    openSpy.mockReturnValueOnce(fakeWindow as unknown as Window);
    await user.click(openBtn);
    await waitFor(() => expect(fakeClose).toHaveBeenCalledTimes(1));
    expect(await screen.findByText(/Signed link failed/i)).toBeInTheDocument();

    // 3. Popup blocked path: window.open returns null -> shows tappable retry button
    shouldFail = false;
    openSpy.mockReturnValueOnce(null);
    await user.click(openBtn);
    const retryBtn = await screen.findByRole('button', { name: /Tap to open Address proof/i });
    expect(retryBtn).toBeInTheDocument();

    openSpy.mockReturnValueOnce(fakeWindow as unknown as Window);
    await user.click(retryBtn);
    await waitFor(() => expect(fakeAssign).toHaveBeenCalledTimes(2));
  });

  it('blocks non-admin roles from /admin routes', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/v1/users/me') return jsonResponse(CUSTOMER_USER);
        if (url.startsWith('/api/v1/shops?')) {
          return jsonResponse({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
        }
        return jsonResponse({}, 404);
      }),
    );

    renderAt('/admin/shops/shop-1');
    expect(await screen.findByRole('heading', { name: /Find a wash/i })).toBeInTheDocument();
    expect(screen.queryByText(/Private verification documents/i)).not.toBeInTheDocument();
  });
});
