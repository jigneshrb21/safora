export type UserRole = 'CUSTOMER' | 'STAFF' | 'OWNER' | 'ADMIN';
export type UserStatus = 'ACTIVE' | 'SUSPENDED' | 'DELETED';
export type VehicleType = 'BIKE' | 'HATCHBACK' | 'SEDAN' | 'SUV';
export type ShopType = 'BIKE' | 'CAR' | 'BOTH';
export type ShopOpenState = 'OPEN' | 'BUSY' | 'CLOSED';
export type ShopStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'SUSPENDED';
export type ServiceType = 'BIKE_WASH' | 'CAR_NORMAL' | 'CAR_PREMIUM' | 'CUSTOM';
export type BookingSource = 'ONLINE' | 'QR_WALK_IN' | 'STAFF_WALK_IN';
export type BookingStatus =
  | 'REQUESTED'
  | 'ACCEPTED'
  | 'WAITING'
  | 'WASHING'
  | 'DONE'
  | 'PAID'
  | 'REJECTED'
  | 'CANCELLED'
  | 'NO_SHOW';
export type PaidMode = 'CASH' | 'UPI' | 'CARD' | 'OTHER';

export interface UserProfile {
  id: string;
  name: string;
  phone: string;
  email: string | null;
  role: UserRole;
  status: UserStatus;
  mustChangePassword: boolean;
  privacyAcceptedAt: string | null;
  shopId: string | null;
}

export interface ApiErrorBody {
  code: string;
  message: string;
  fields: Record<string, string>;
}

export interface AuthResponse {
  user: UserProfile;
  expiresInSeconds: number;
}

export interface MfaChallengeResponse {
  mfaRequired: true;
  mfaChallengeToken: string;
}

export type LoginResponse = AuthResponse | MfaChallengeResponse;

export function isMfaChallenge(response: LoginResponse): response is MfaChallengeResponse {
  return 'mfaRequired' in response && response.mfaRequired === true;
}

export interface RegisterRequest {
  name: string;
  phone: string;
  email: string;
  password: string;
  role: 'CUSTOMER' | 'OWNER';
  privacyAccepted: boolean;
  clientType: 'WEB';
}

export interface LoginRequest {
  identifier: string;
  password: string;
  clientType: 'WEB';
}

export interface VerifyTotpRequest {
  mfaChallengeToken: string;
  code: string;
  clientType: 'WEB';
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}

export function roleHomePath(role: UserRole): string {
  switch (role) {
    case 'CUSTOMER':
      return '/app';
    case 'OWNER':
    case 'STAFF':
      return '/partner';
    case 'ADMIN':
      return '/admin';
  }
}

export interface PagedResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface WaitRange {
  min: number;
  max: number;
}

export interface ShopSummary {
  id: string;
  name: string;
  city: string;
  pinCode: string;
  latitude: number;
  longitude: number;
  distanceKm: number | null;
  shopType: ShopType;
  openState: ShopOpenState;
  onlineBookingEnabled: boolean;
  startingPricePaise: number | null;
  waitRangeMin: WaitRange | null;
  frontPhotoUrl: string | null;
}

export interface ShopHour {
  weekday: number;
  opensAt: string | null;
  closesAt: string | null;
  closed: boolean;
}

export interface ShopPhoto {
  id: string;
  kind: 'FRONT' | 'GALLERY';
  imagekitFileId: string;
  filePath: string;
  url: string;
  mimeType: string;
  sizeBytes: number | null;
  sortOrder: number;
  createdAt: string;
}

export interface ServicePrice {
  id: string;
  vehicleType: VehicleType;
  pricePaise: number;
  durationMin: number;
}

export interface ShopServiceItem {
  id: string;
  name: string;
  type: ServiceType;
  description: string | null;
  active: boolean;
  prices: ServicePrice[];
}

export interface ShopDetail {
  id: string;
  name: string;
  phone: string;
  address: string;
  city: string;
  pinCode: string;
  latitude: number;
  longitude: number;
  bays: number;
  shopType: ShopType;
  status: ShopStatus;
  openState: ShopOpenState;
  onlineBookingEnabled: boolean;
  gstin: string | null;
  hours: ShopHour[];
  photos: ShopPhoto[];
  services: ShopServiceItem[];
  waitRangeMin: WaitRange | null;
}

export interface SlotItem {
  start: string;
  end: string;
  available: boolean;
}

export interface SlotsResponse {
  shopId: string;
  serviceId: string;
  vehicleType: VehicleType;
  date: string;
  durationMin: number;
  pricePaise: number;
  slots: SlotItem[];
}

export interface Vehicle {
  id: string;
  vehicleType: VehicleType;
  number: string;
}

export interface VehicleListResponse {
  items: Vehicle[];
}

export interface BookingEventItem {
  id: string;
  fromStatus: string | null;
  toStatus: string;
  eventType: string;
  actorId: string | null;
  note: string | null;
  metadata?: Record<string, unknown>;
  createdAt: string;
}

export interface Booking {
  id: string;
  shopId: string;
  shopName: string | null;
  shopPhone: string | null;
  customerId: string | null;
  guestName: string | null;
  guestPhone: string | null;
  serviceId: string;
  serviceName: string | null;
  source: BookingSource;
  status: BookingStatus;
  token: string | null;
  vehicleType: VehicleType;
  vehicleNumber: string;
  pricePaise: number;
  durationMin: number;
  slotStart: string;
  slotEnd: string;
  requestExpiresAt: string | null;
  acceptedAt: string | null;
  arrivedAt: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  paidAt: string | null;
  paidMode: PaidMode | null;
  cancelledById: string | null;
  cancelReason: string | null;
  startCodeBypassed: boolean;
  position: number | null;
  waitRangeMin: WaitRange | null;
  startCode?: string | null;
  createdAt: string;
  events?: BookingEventItem[];
}

export interface QrWalkInCreated {
  id: string;
  status: BookingStatus;
  trackingToken: string;
  trackingUrl: string;
  pricePaise: number;
  durationMin: number;
  requestExpiresAt: string;
}

export interface PublicTracking {
  status: BookingStatus;
  token: string | null;
  startCode?: string | null;
  vehicleType: VehicleType;
  vehicleNumber: string;
  pricePaise: number;
  durationMin: number;
  position: number | null;
  waitRangeMin: WaitRange | null;
  shopName: string;
  shopPhone: string;
  requestExpiresAt: string | null;
}

export const ACTIVE_BOOKING_STATUSES: ReadonlySet<BookingStatus> = new Set([
  'REQUESTED',
  'ACCEPTED',
  'WAITING',
  'WASHING',
]);

export const FINAL_BOOKING_STATUSES: ReadonlySet<BookingStatus> = new Set([
  'PAID',
  'REJECTED',
  'CANCELLED',
  'NO_SHOW',
]);

export const CANCELLABLE_BOOKING_STATUSES: ReadonlySet<BookingStatus> = new Set([
  'REQUESTED',
  'ACCEPTED',
  'WAITING',
]);
