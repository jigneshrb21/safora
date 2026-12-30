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

export type PhotoKind = 'FRONT' | 'GALLERY';
export type DocumentKind = 'ADDRESS_PROOF' | 'OWNER_ID' | 'GST_PROOF';

export interface OwnerShopSummary {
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
  gstin: string | null;
  onlineBookingEnabled: boolean;
  latestRejectionReason: string | null;
  latestStatusReason: string | null;
  hours: ShopHour[];
}

export interface OwnerShopListResponse {
  items: OwnerShopSummary[];
}

export interface ManageShopPhoto {
  id: string;
  kind: PhotoKind;
  url: string;
  mimeType: string;
  sizeBytes: number | null;
  sortOrder: number;
  createdAt: string;
}

export interface ShopManageDetail {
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
  latestRejectionReason: string | null;
  latestStatusReason: string | null;
  hours: ShopHour[];
  photos: ManageShopPhoto[];
  services: ShopServiceItem[];
}

export interface ShopHourInput {
  weekday: number;
  opensAt: string | null;
  closesAt: string | null;
  closed: boolean;
}

export interface CreateShopRequest {
  name: string;
  phone: string;
  address: string;
  city: string;
  pinCode: string;
  latitude: number;
  longitude: number;
  bays: number;
  shopType: ShopType;
  gstin: string | null;
  hours: ShopHourInput[];
}

export interface UpdateShopRequest extends CreateShopRequest {
  openState?: ShopOpenState;
}

export interface ServicePriceInput {
  vehicleType: VehicleType;
  pricePaise: number;
  durationMin: number;
}

export interface CreateServiceRequest {
  name: string;
  type: ServiceType;
  description: string | null;
  prices: ServicePriceInput[];
}

export interface UpdateServiceRequest {
  name: string;
  description: string | null;
  active?: boolean;
  prices: ServicePriceInput[];
}

export interface MediaSignatureResponse {
  uploadUrl: string;
  token: string;
  publicKey: string;
  urlEndpoint: string;
  folder: string;
  fileName: string;
  isPrivateFile: boolean;
  checks: string;
  expiresAt: number;
}

export interface DocumentMetadata {
  id: string;
  kind: DocumentKind;
  mimeType: string;
  sizeBytes: number | null;
  createdAt: string;
}

export interface DocumentListResponse {
  items: DocumentMetadata[];
}

export interface SignedUrlResponse {
  url: string;
  expiresInSeconds: number;
}

export interface StaffMember {
  userId: string;
  name: string;
  phone: string;
  email: string | null;
  active: boolean;
  mustChangePassword: boolean;
  createdAt: string;
}

export interface StaffListResponse {
  items: StaffMember[];
}

export interface QueueResponse {
  shopId: string;
  bays: number;
  openState: ShopOpenState;
  onlineBookingEnabled: boolean;
  requests: Booking[];
  accepted: Booking[];
  waiting: Booking[];
  washing: Booking[];
  done: Booking[];
}

export interface EarningsResponse {
  shopId: string;
  from: string;
  to: string;
  totalBookings: number;
  totalPaise: number;
  byPaymentMode: Record<PaidMode, number>;
}

export interface ShopFeeRecord {
  id: string;
  shopId: string;
  adminId: string;
  amountPaise: number;
  validFrom: string;
  validTo: string;
  reference: string | null;
  note: string | null;
  createdAt: string;
}

export interface OwnerFeesResponse {
  onlineBookingEnabled: boolean;
  currentValidTo: string | null;
  items: ShopFeeRecord[];
}

export interface ShopQrResponse {
  shopId: string;
  walkInUrl: string;
}

export type ApprovalDecision = 'APPROVED' | 'REJECTED' | 'SUSPENDED' | 'REINSTATED';

export interface AdminShopSummary {
  id: string;
  name: string;
  phone: string;
  city: string;
  pinCode: string;
  shopType: ShopType;
  status: ShopStatus;
  openState: ShopOpenState;
  onlineBookingEnabled: boolean;
  createdAt: string;
}

export interface AdminOwnerContact {
  id: string;
  name: string;
  phone: string;
  email: string | null;
}

export interface AdminApproval {
  id: string;
  adminId: string;
  decision: ApprovalDecision;
  reason: string | null;
  createdAt: string;
}

export interface AdminShopDetail {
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
  gstin: string | null;
  owner: AdminOwnerContact | null;
  onlineBookingEnabled: boolean;
  feeValidTo: string | null;
  hours: ShopHour[];
  photos: ShopPhoto[];
  documents: DocumentMetadata[];
  services: ShopServiceItem[];
  approvals: AdminApproval[];
}

export interface AdminDecisionResponse {
  shopId: string;
  status: ShopStatus;
  approval: AdminApproval;
}

export interface CreateShopFeeRequest {
  amountPaise: number;
  validFrom: string;
  validTo: string;
  reference: string | null;
  note: string | null;
}
