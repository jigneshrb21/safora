import type {
  BookingSource,
  BookingStatus,
  DocumentKind,
  PaidMode,
  ServiceType,
  ShopOpenState,
  ShopStatus,
  ShopType,
  VehicleType,
  WaitRange,
} from './types';

export const IST_TIME_ZONE = 'Asia/Kolkata';

const WEEKDAY_NAMES = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];

export const VEHICLE_LABELS: Record<VehicleType, string> = {
  BIKE: 'Bike',
  HATCHBACK: 'Hatchback',
  SEDAN: 'Sedan',
  SUV: 'SUV',
};

export const SERVICE_TYPE_LABELS: Record<ServiceType, string> = {
  BIKE_WASH: 'Bike wash',
  CAR_NORMAL: 'Normal wash',
  CAR_PREMIUM: 'Premium wash',
  CUSTOM: 'Custom service',
};

export function formatPaise(paise: number): string {
  const rupees = paise / 100;
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: Number.isInteger(rupees) ? 0 : 2,
    maximumFractionDigits: 2,
  }).format(rupees);
}

export function formatWaitRange(range: WaitRange | null | undefined): string {
  if (!range) {
    return 'Wait unavailable';
  }
  if (range.min === 0 && range.max <= 10) {
    return 'Free now';
  }
  return `About ${range.min}–${range.max} min`;
}

export function formatWeekday(weekday: number): string {
  return WEEKDAY_NAMES[weekday - 1] ?? `Day ${weekday}`;
}

export function todayIstDate(now: Date = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: IST_TIME_ZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(now);
}

export function addDaysIsoDate(isoDate: string, days: number): string {
  const [y, m, d] = isoDate.split('-').map(Number);
  const utc = new Date(Date.UTC(y, m - 1, d + days));
  return utc.toISOString().slice(0, 10);
}

export function formatDateLabel(isoDate: string): string {
  const today = todayIstDate();
  if (isoDate === today) {
    return 'Today';
  }
  if (isoDate === addDaysIsoDate(today, 1)) {
    return 'Tomorrow';
  }
  const [y, m, d] = isoDate.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d, 6, 0, 0));
  return new Intl.DateTimeFormat('en-IN', {
    timeZone: IST_TIME_ZONE,
    weekday: 'short',
    day: 'numeric',
    month: 'short',
  }).format(dt);
}

export function formatIstTime(isoInstant: string): string {
  return new Intl.DateTimeFormat('en-IN', {
    timeZone: IST_TIME_ZONE,
    hour: '2-digit',
    minute: '2-digit',
    hour12: true,
  }).format(new Date(isoInstant));
}

export function formatIstDateTime(isoInstant: string): string {
  return new Intl.DateTimeFormat('en-IN', {
    timeZone: IST_TIME_ZONE,
    day: 'numeric',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
    hour12: true,
  }).format(new Date(isoInstant));
}

export function formatTimeHm(hm: string | null): string {
  if (!hm) {
    return '';
  }
  const [hStr, mStr] = hm.split(':');
  const h = Number(hStr);
  const m = Number(mStr ?? '0');
  if (Number.isNaN(h) || Number.isNaN(m)) {
    return hm;
  }
  const suffix = h >= 12 ? 'pm' : 'am';
  const h12 = h % 12 === 0 ? 12 : h % 12;
  return `${h12}:${String(m).padStart(2, '0')} ${suffix}`;
}

export function directionsUrl(lat: number, lng: number): string {
  return `https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(`${lat},${lng}`)}`;
}

export function openStateMeta(openState: ShopOpenState): {
  label: string;
  tone: 'ok' | 'warn' | 'danger';
} {
  switch (openState) {
    case 'OPEN':
      return { label: 'Open', tone: 'ok' };
    case 'BUSY':
      return { label: 'Busy (walk-ins only)', tone: 'warn' };
    case 'CLOSED':
      return { label: 'Closed', tone: 'danger' };
  }
}

export function bookingStatusMeta(status: BookingStatus): {
  label: string;
  tone: 'neutral' | 'blue' | 'aqua' | 'ok' | 'warn' | 'danger';
} {
  switch (status) {
    case 'REQUESTED':
      return { label: 'Requested', tone: 'warn' };
    case 'ACCEPTED':
      return { label: 'Accepted', tone: 'blue' };
    case 'WAITING':
      return { label: 'Waiting', tone: 'aqua' };
    case 'WASHING':
      return { label: 'Washing', tone: 'blue' };
    case 'DONE':
      return { label: 'Done', tone: 'ok' };
    case 'PAID':
      return { label: 'Paid', tone: 'ok' };
    case 'REJECTED':
      return { label: 'Rejected', tone: 'danger' };
    case 'CANCELLED':
      return { label: 'Cancelled', tone: 'neutral' };
    case 'NO_SHOW':
      return { label: 'No-show', tone: 'danger' };
  }
}

export function shopStatusMeta(status: ShopStatus): {
  label: string;
  tone: 'neutral' | 'blue' | 'aqua' | 'ok' | 'warn' | 'danger';
} {
  switch (status) {
    case 'PENDING':
      return { label: 'Pending review', tone: 'warn' };
    case 'APPROVED':
      return { label: 'Approved', tone: 'ok' };
    case 'REJECTED':
      return { label: 'Rejected', tone: 'danger' };
    case 'SUSPENDED':
      return { label: 'Suspended', tone: 'danger' };
  }
}

export const SHOP_TYPE_LABELS: Record<ShopType, string> = {
  BIKE: 'Bikes only',
  CAR: 'Cars only',
  BOTH: 'Bikes & cars',
};

export const DOCUMENT_KIND_LABELS: Record<DocumentKind, string> = {
  ADDRESS_PROOF: 'Address proof (required)',
  OWNER_ID: 'Owner ID (optional)',
  GST_PROOF: 'GST proof (optional)',
};

export const BOOKING_SOURCE_LABELS: Record<BookingSource, string> = {
  ONLINE: 'Online',
  QR_WALK_IN: 'QR walk-in',
  STAFF_WALK_IN: 'Walk-in',
};

export const PAID_MODE_LABELS: Record<PaidMode, string> = {
  CASH: 'Cash',
  UPI: 'UPI',
  CARD: 'Card',
  OTHER: 'Other',
};

export function allowedVehiclesForShopType(shopType: ShopType): VehicleType[] {
  switch (shopType) {
    case 'BIKE':
      return ['BIKE'];
    case 'CAR':
      return ['HATCHBACK', 'SEDAN', 'SUV'];
    case 'BOTH':
      return ['BIKE', 'HATCHBACK', 'SEDAN', 'SUV'];
  }
}

export function rupeesInputToPaise(value: string): number | null {
  const trimmed = value.trim();
  if (!trimmed) return null;
  const num = Number(trimmed);
  if (!Number.isFinite(num) || num < 0) return null;
  return Math.round(num * 100);
}

export function paiseToRupeesInput(paise: number): string {
  const rupees = paise / 100;
  return Number.isInteger(rupees) ? String(rupees) : rupees.toFixed(2);
}

export function formatBytes(bytes: number | null): string {
  if (!bytes || bytes <= 0) return '';
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}
