import { apiRequest } from './apiClient';
import type {
  Booking,
  PagedResponse,
  PublicTracking,
  QrWalkInCreated,
  ShopDetail,
  ShopSummary,
  SlotsResponse,
  Vehicle,
  VehicleListResponse,
  VehicleType,
} from './types';

export interface ShopListQuery {
  lat?: number;
  lng?: number;
  pinCode?: string;
  q?: string;
  vehicle?: VehicleType;
  sort?: 'nearest' | 'cheapest' | 'shortest_wait';
  page?: number;
  size?: number;
}

export function listShops(query: ShopListQuery): Promise<PagedResponse<ShopSummary>> {
  const params = new URLSearchParams();
  if (query.lat !== undefined) params.set('lat', String(query.lat));
  if (query.lng !== undefined) params.set('lng', String(query.lng));
  if (query.pinCode) params.set('pinCode', query.pinCode);
  if (query.q) params.set('q', query.q);
  if (query.vehicle) params.set('vehicle', query.vehicle);
  if (query.sort) params.set('sort', query.sort);
  params.set('page', String(query.page ?? 0));
  params.set('size', String(query.size ?? 20));
  return apiRequest<PagedResponse<ShopSummary>>(`/shops?${params.toString()}`);
}

export function getShopDetail(shopId: string): Promise<ShopDetail> {
  return apiRequest<ShopDetail>(`/shops/${encodeURIComponent(shopId)}`);
}

export function getShopSlots(
  shopId: string,
  serviceId: string,
  vehicleType: VehicleType,
  date: string,
): Promise<SlotsResponse> {
  const params = new URLSearchParams({ serviceId, vehicleType, date });
  return apiRequest<SlotsResponse>(`/shops/${encodeURIComponent(shopId)}/slots?${params.toString()}`);
}

export function listVehicles(): Promise<VehicleListResponse> {
  return apiRequest<VehicleListResponse>('/vehicles');
}

export function createVehicle(body: { vehicleType: VehicleType; number: string }): Promise<Vehicle> {
  return apiRequest<Vehicle>('/vehicles', { method: 'POST', body });
}

export function updateVehicle(
  id: string,
  body: { vehicleType: VehicleType; number: string },
): Promise<Vehicle> {
  return apiRequest<Vehicle>(`/vehicles/${encodeURIComponent(id)}`, { method: 'PUT', body });
}

export function deleteVehicle(id: string): Promise<void> {
  return apiRequest<void>(`/vehicles/${encodeURIComponent(id)}`, { method: 'DELETE' });
}

export function createOnlineBooking(body: {
  shopId: string;
  serviceId: string;
  vehicleType: VehicleType;
  vehicleNumber: string;
  slotStart: string;
}): Promise<Booking> {
  return apiRequest<Booking>('/bookings', { method: 'POST', body });
}

export function listMyBookings(
  scope: 'active' | 'history' | 'all' = 'all',
  page = 0,
  size = 20,
): Promise<PagedResponse<Booking>> {
  const params = new URLSearchParams({ scope, page: String(page), size: String(size) });
  return apiRequest<PagedResponse<Booking>>(`/bookings/mine?${params.toString()}`);
}

export function getBookingDetail(bookingId: string): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}`);
}

export function cancelBooking(bookingId: string, reason?: string): Promise<Booking> {
  return apiRequest<Booking>(`/bookings/${encodeURIComponent(bookingId)}/cancel`, {
    method: 'POST',
    body: reason ? { reason } : {},
  });
}

export function createQrWalkIn(
  shopId: string,
  body: {
    serviceId: string;
    vehicleType: VehicleType;
    vehicleNumber: string;
    guestName?: string;
    guestPhone: string;
  },
): Promise<QrWalkInCreated> {
  return apiRequest<QrWalkInCreated>(`/public/shops/${encodeURIComponent(shopId)}/walk-ins`, {
    method: 'POST',
    body,
    skipAuthRefresh: true,
  });
}

export function getPublicTracking(trackingToken: string): Promise<PublicTracking> {
  return apiRequest<PublicTracking>(`/public/bookings/${encodeURIComponent(trackingToken)}`, {
    skipAuthRefresh: true,
  });
}

export function cancelPublicTracking(trackingToken: string): Promise<{ status: string }> {
  return apiRequest<{ status: string }>(`/public/bookings/${encodeURIComponent(trackingToken)}/cancel`, {
    method: 'POST',
    body: {},
    skipAuthRefresh: true,
  });
}
