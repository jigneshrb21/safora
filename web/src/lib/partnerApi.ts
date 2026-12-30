import { apiRequest } from './apiClient';
import type {
  Booking,
  CreateServiceRequest,
  CreateShopRequest,
  DocumentKind,
  DocumentListResponse,
  DocumentMetadata,
  EarningsResponse,
  MediaSignatureResponse,
  OwnerFeesResponse,
  OwnerShopListResponse,
  OwnerShopSummary,
  PaidMode,
  PhotoKind,
  QueueResponse,
  ShopManageDetail,
  ShopOpenState,
  ShopPhoto,
  ShopQrResponse,
  ShopServiceItem,
  ShopStatus,
  SignedUrlResponse,
  StaffListResponse,
  StaffMember,
  UpdateServiceRequest,
  UpdateShopRequest,
  VehicleType,
} from './types';

export function listMyShops(): Promise<OwnerShopListResponse> {
  return apiRequest<OwnerShopListResponse>('/shops/mine');
}

export function getShopManage(shopId: string): Promise<ShopManageDetail> {
  return apiRequest<ShopManageDetail>(`/shops/${encodeURIComponent(shopId)}/manage`);
}

export function createShop(body: CreateShopRequest): Promise<OwnerShopSummary> {
  return apiRequest<OwnerShopSummary>('/shops', { method: 'POST', body });
}

export function updateShop(shopId: string, body: UpdateShopRequest): Promise<OwnerShopSummary> {
  return apiRequest<OwnerShopSummary>(`/shops/${encodeURIComponent(shopId)}`, {
    method: 'PUT',
    body,
  });
}

export function updateShopOpenState(
  shopId: string,
  openState: ShopOpenState,
): Promise<{ id: string; openState: ShopOpenState }> {
  return apiRequest<{ id: string; openState: ShopOpenState }>(
    `/shops/${encodeURIComponent(shopId)}/open-state`,
    { method: 'PATCH', body: { openState } },
  );
}

export function resubmitShop(shopId: string): Promise<{ id: string; status: ShopStatus }> {
  return apiRequest<{ id: string; status: ShopStatus }>(
    `/shops/${encodeURIComponent(shopId)}/resubmit`,
    { method: 'POST', body: {} },
  );
}

export function createMediaSignature(
  shopId: string,
  body: { target: 'PHOTO' | 'DOCUMENT'; kind: PhotoKind | DocumentKind; mimeType: string; sizeBytes: number },
): Promise<MediaSignatureResponse> {
  return apiRequest<MediaSignatureResponse>(`/shops/${encodeURIComponent(shopId)}/media/signature`, {
    method: 'POST',
    body,
  });
}

export function registerPhoto(
  shopId: string,
  body: { kind: PhotoKind; imagekitFileId: string; sortOrder?: number },
): Promise<ShopPhoto> {
  return apiRequest<ShopPhoto>(`/shops/${encodeURIComponent(shopId)}/photos`, {
    method: 'POST',
    body,
  });
}

export function deletePhoto(shopId: string, photoId: string): Promise<void> {
  return apiRequest<void>(
    `/shops/${encodeURIComponent(shopId)}/photos/${encodeURIComponent(photoId)}`,
    { method: 'DELETE' },
  );
}

export function listDocuments(shopId: string): Promise<DocumentListResponse> {
  return apiRequest<DocumentListResponse>(`/shops/${encodeURIComponent(shopId)}/documents`);
}

export function registerDocument(
  shopId: string,
  body: { kind: DocumentKind; imagekitFileId: string },
): Promise<DocumentMetadata> {
  return apiRequest<DocumentMetadata>(`/shops/${encodeURIComponent(shopId)}/documents`, {
    method: 'POST',
    body,
  });
}

export function getDocumentSignedUrl(shopId: string, docId: string): Promise<SignedUrlResponse> {
  return apiRequest<SignedUrlResponse>(
    `/shops/${encodeURIComponent(shopId)}/documents/${encodeURIComponent(docId)}/url`,
  );
}

export function deleteDocument(shopId: string, docId: string): Promise<void> {
  return apiRequest<void>(
    `/shops/${encodeURIComponent(shopId)}/documents/${encodeURIComponent(docId)}`,
    { method: 'DELETE' },
  );
}

export function createService(shopId: string, body: CreateServiceRequest): Promise<ShopServiceItem> {
  return apiRequest<ShopServiceItem>(`/shops/${encodeURIComponent(shopId)}/services`, {
    method: 'POST',
    body,
  });
}

export function updateService(
  shopId: string,
  serviceId: string,
  body: UpdateServiceRequest,
): Promise<ShopServiceItem> {
  return apiRequest<ShopServiceItem>(
    `/shops/${encodeURIComponent(shopId)}/services/${encodeURIComponent(serviceId)}`,
    { method: 'PUT', body },
  );
}

export function deactivateService(shopId: string, serviceId: string): Promise<void> {
  return apiRequest<void>(
    `/shops/${encodeURIComponent(shopId)}/services/${encodeURIComponent(serviceId)}`,
    { method: 'DELETE' },
  );
}

export function listStaff(shopId: string): Promise<StaffListResponse> {
  return apiRequest<StaffListResponse>(`/shops/${encodeURIComponent(shopId)}/staff`);
}

export function addStaff(
  shopId: string,
  body: { name: string; phone: string; email?: string | null; temporaryPassword: string },
): Promise<StaffMember> {
  return apiRequest<StaffMember>(`/shops/${encodeURIComponent(shopId)}/staff`, {
    method: 'POST',
    body,
  });
}

export function updateStaff(
  shopId: string,
  userId: string,
  body: { active?: boolean; temporaryPassword?: string },
): Promise<StaffMember> {
  return apiRequest<StaffMember>(
    `/shops/${encodeURIComponent(shopId)}/staff/${encodeURIComponent(userId)}`,
    { method: 'PATCH', body },
  );
}

export function removeStaff(shopId: string, userId: string): Promise<void> {
  return apiRequest<void>(
    `/shops/${encodeURIComponent(shopId)}/staff/${encodeURIComponent(userId)}`,
    { method: 'DELETE' },
  );
}

export function getShopQueue(shopId: string, date?: string): Promise<QueueResponse> {
  const qs = date ? `?date=${encodeURIComponent(date)}` : '';
  return apiRequest<QueueResponse>(`/shops/${encodeURIComponent(shopId)}/queue${qs}`);
}

export function createStaffWalkIn(
  shopId: string,
  body: {
    serviceId: string;
    vehicleType: VehicleType;
    vehicleNumber: string;
    guestName?: string;
    guestPhone?: string;
  },
): Promise<Booking> {
  return apiRequest<Booking>(`/shops/${encodeURIComponent(shopId)}/walk-ins`, {
    method: 'POST',
    body,
  });
}

export function acceptBooking(bookingId: string): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/accept`, {
    method: 'POST',
    body: {},
  });
}

export function rejectBooking(bookingId: string, reason?: string): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/reject`, {
    method: 'POST',
    body: reason ? { reason } : {},
  });
}

export function arriveBooking(bookingId: string): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/arrive`, {
    method: 'POST',
    body: {},
  });
}

export function startBooking(
  bookingId: string,
  body: { startCode?: string; bypassStartCode?: boolean; reason?: string },
): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/start`, {
    method: 'POST',
    body,
  });
}

export function doneBooking(bookingId: string): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/done`, {
    method: 'POST',
    body: {},
  });
}

export function paidBooking(bookingId: string, paidMode: PaidMode): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/paid`, {
    method: 'POST',
    body: { paidMode },
  });
}

export function noShowBooking(bookingId: string, note?: string): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/no-show`, {
    method: 'POST',
    body: note ? { note } : {},
  });
}

export function partnerCancelBooking(bookingId: string, reason: string): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/cancel`, {
    method: 'POST',
    body: { reason },
  });
}

export function correctBookingVehicle(
  bookingId: string,
  body: { vehicleType: VehicleType; customerConfirmed: true; note?: string },
): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/vehicle`, {
    method: 'PATCH',
    body,
  });
}

export function getShopEarnings(
  shopId: string,
  from?: string,
  to?: string,
): Promise<EarningsResponse> {
  const params = new URLSearchParams();
  if (from) params.set('from', from);
  if (to) params.set('to', to);
  const qs = params.toString() ? `?${params.toString()}` : '';
  return apiRequest<EarningsResponse>(`/shops/${encodeURIComponent(shopId)}/earnings${qs}`);
}

export function getShopFees(shopId: string): Promise<OwnerFeesResponse> {
  return apiRequest<OwnerFeesResponse>(`/shops/${encodeURIComponent(shopId)}/fees`);
}

export function getShopQr(shopId: string): Promise<ShopQrResponse> {
  return apiRequest<ShopQrResponse>(`/shops/${encodeURIComponent(shopId)}/qr`);
}
