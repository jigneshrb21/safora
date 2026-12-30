import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { AuthProvider } from '../auth/AuthContext';
import { uploadToImageKitV2, validateUploadFile } from '../lib/imagekitUpload';
import { PartnerOnboardingPage } from '../pages/PartnerOnboardingPage';

vi.mock('../components/LocationPickerMap', () => ({
  LocationPickerMap: ({
    latitude,
    longitude,
    onChange,
  }: {
    latitude: number;
    longitude: number;
    onChange: (lat: number, lng: number) => void;
  }) => (
    <div>
      <span>
        Pin: {latitude},{longitude}
      </span>
      <button type="button" onClick={() => onChange(18.55, 73.88)}>
        Move pin
      </button>
    </div>
  ),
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

function renderOnboarding() {
  const qc = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={['/partner/onboarding']}>
        <AuthProvider>
          <Routes>
            <Route path="/partner/onboarding" element={<PartnerOnboardingPage />} />
            <Route path="/partner" element={<div>Partner Queue</div>} />
          </Routes>
        </AuthProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe('ImageKit V2 upload helper', () => {
  it('sends isPrivateFile as literal text "true" or "false"', async () => {
    const captured: FormData[] = [];
    const fakeFetch = vi.fn(async (_input: RequestInfo | URL, init?: RequestInit) => {
      captured.push(init?.body as FormData);
      return jsonResponse({ fileId: 'ik-file-123' }, 200);
    }) as unknown as typeof fetch;

    const photo = new File(['abc'], 'front.jpg', { type: 'image/jpeg' });
    const doc = new File(['pdf'], 'addr.pdf', { type: 'application/pdf' });

    const photoId = await uploadToImageKitV2(
      'https://upload.imagekit.io/api/v2/files/upload',
      {
        token: 'jwt-1',
        fileName: 'a.jpg',
        folder: '/shops/s1/photos',
        isPrivateFile: false,
        checks: 'c1',
      },
      photo,
      fakeFetch,
    );
    const docId = await uploadToImageKitV2(
      'https://upload.imagekit.io/api/v2/files/upload',
      {
        token: 'jwt-2',
        fileName: 'b.pdf',
        folder: '/shops/s1/documents',
        isPrivateFile: true,
        checks: 'c2',
      },
      doc,
      fakeFetch,
    );

    expect(photoId).toBe('ik-file-123');
    expect(docId).toBe('ik-file-123');
    expect(captured[0].get('isPrivateFile')).toBe('false');
    expect(captured[1].get('isPrivateFile')).toBe('true');
    expect(captured[0].get('token')).toBe('jwt-1');
    expect(captured[1].get('token')).toBe('jwt-2');
  });

  it('validates MIME types and 5 MB limit', () => {
    const bad = new File(['x'], 'doc.txt', { type: 'text/plain' });
    expect(validateUploadFile(bad, 'PHOTO')).toMatch(/JPG, PNG, or WebP/i);
    expect(validateUploadFile(bad, 'DOCUMENT')).toMatch(/PDF, JPG, or PNG/i);

    const big = new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'big.jpg', {
      type: 'image/jpeg',
    });
    expect(validateUploadFile(big, 'PHOTO')).toMatch(/5 MB/i);
  });
});

describe('PartnerOnboardingPage', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('resumes an existing REJECTED shop with reason and updates instead of creating a second shop', async () => {
    let postShopsCalled = false;
    let putShopCalled = false;
    let resubmitCalled = false;

    const existingShop = {
      id: 'shop-1',
      name: 'Aqua Shine',
      phone: '9876543210',
      address: '12 MG Road',
      city: 'Pune',
      pinCode: '411001',
      latitude: 18.52,
      longitude: 73.85,
      bays: 2,
      shopType: 'BIKE',
      status: 'REJECTED',
      openState: 'OPEN',
      gstin: null,
      onlineBookingEnabled: false,
      latestRejectionReason: 'Front photo is blurry',
      latestStatusReason: 'Front photo is blurry',
      hours: [{ weekday: 1, opensAt: '09:00', closesAt: '20:00', closed: false }],
    };

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const method = init?.method ?? 'GET';
        if (url === '/api/v1/users/me') return jsonResponse(OWNER_USER);
        if (url === '/api/v1/shops/mine') return jsonResponse({ items: [existingShop] });
        if (url === '/api/v1/shops/shop-1/manage') {
          return jsonResponse({
            ...existingShop,
            photos: [
              {
                id: 'p-1',
                kind: 'FRONT',
                url: 'https://ik.test/front.jpg',
                mimeType: 'image/jpeg',
                sizeBytes: 12000,
                sortOrder: 0,
                createdAt: '2026-12-01T00:00:00Z',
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
          });
        }
        if (url === '/api/v1/shops/shop-1/documents') {
          return jsonResponse({
            items: [
              {
                id: 'doc-1',
                kind: 'ADDRESS_PROOF',
                mimeType: 'application/pdf',
                sizeBytes: 22000,
                createdAt: '2026-12-01T00:00:00Z',
              },
            ],
          });
        }
        if (url === '/api/v1/shops' && method === 'POST') {
          postShopsCalled = true;
          return jsonResponse(existingShop, 201);
        }
        if (url === '/api/v1/shops/shop-1' && method === 'PUT') {
          putShopCalled = true;
          return jsonResponse(existingShop, 200);
        }
        if (url === '/api/v1/shops/shop-1/resubmit' && method === 'POST') {
          resubmitCalled = true;
          return jsonResponse({ id: 'shop-1', status: 'PENDING' }, 200);
        }
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not found', fields: {} }, 404);
      }),
    );

    const user = userEvent.setup();
    renderOnboarding();

    expect(await screen.findByText(/Front photo is blurry/i)).toBeInTheDocument();
    expect(screen.getByDisplayValue('Aqua Shine')).toBeInTheDocument();
    expect(screen.getByText(/no duplicate shop will be created/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Next: Hours & bays/i }));
    await user.click(screen.getByRole('button', { name: /Save & continue/i }));
    expect(await screen.findByText(/Mandatory rates complete/i)).toBeInTheDocument();
    expect(putShopCalled).toBe(true);
    expect(postShopsCalled).toBe(false);

    await user.click(screen.getByRole('button', { name: /Next: Photo & proof/i }));
    expect(await screen.findByText(/Never enter or upload Aadhaar numbers/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Next: Review & submit/i }));
    const resubmitBtn = await screen.findByRole('button', { name: /Resubmit for review/i });
    expect(resubmitBtn).toBeEnabled();
    await user.click(resubmitBtn);

    await waitFor(() => expect(resubmitCalled).toBe(true));
    expect(await screen.findByText(/submitted for admin review/i)).toBeInTheDocument();
  });

  it('shows SUSPENDED reason banner', async () => {
    const suspendedShop = {
      id: 'shop-1',
      name: 'Suspended Wash',
      phone: '9876543210',
      address: '12 MG Road',
      city: 'Pune',
      pinCode: '411001',
      latitude: 18.52,
      longitude: 73.85,
      bays: 1,
      shopType: 'BIKE',
      status: 'SUSPENDED',
      openState: 'CLOSED',
      gstin: null,
      onlineBookingEnabled: false,
      latestRejectionReason: null,
      latestStatusReason: 'Compliance check pending',
      hours: [],
    };

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/v1/users/me') return jsonResponse(OWNER_USER);
        if (url === '/api/v1/shops/mine') return jsonResponse({ items: [suspendedShop] });
        if (url === '/api/v1/shops/shop-1/manage') {
          return jsonResponse({ ...suspendedShop, photos: [], services: [] });
        }
        if (url === '/api/v1/shops/shop-1/documents') return jsonResponse({ items: [] });
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not found', fields: {} }, 404);
      }),
    );

    renderOnboarding();
    expect(await screen.findByText(/Shop suspended/i)).toBeInTheDocument();
    expect(screen.getByText(/Compliance check pending/i)).toBeInTheDocument();
  });
});
