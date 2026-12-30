import type { ServiceType, ShopHourInput, ShopServiceItem, ShopType, VehicleType } from './types';

export function buildDefaultWeekHours(existing?: ShopHourInput[]): ShopHourInput[] {
  const byDay = new Map((existing ?? []).map((h) => [h.weekday, h]));
  return [1, 2, 3, 4, 5, 6, 7].map((weekday) => {
    const found = byDay.get(weekday);
    if (found) {
      return {
        weekday,
        opensAt: found.opensAt ? found.opensAt.slice(0, 5) : '09:00',
        closesAt: found.closesAt ? found.closesAt.slice(0, 5) : '20:00',
        closed: found.closed,
      };
    }
    return {
      weekday,
      opensAt: '09:00',
      closesAt: '20:00',
      closed: weekday === 7,
    };
  });
}

export function hasMandatoryRates(services: ShopServiceItem[], shopType: ShopType): boolean {
  const active = services.filter((s) => s.active);
  const coverage = new Map<ServiceType, Set<VehicleType>>();
  for (const svc of active) {
    const set = coverage.get(svc.type) ?? new Set<VehicleType>();
    for (const p of svc.prices) set.add(p.vehicleType);
    coverage.set(svc.type, set);
  }
  const bikeOk = coverage.get('BIKE_WASH')?.has('BIKE') ?? false;
  const requiredCars: VehicleType[] = ['HATCHBACK', 'SEDAN', 'SUV'];
  const normalOk = requiredCars.every((v) => coverage.get('CAR_NORMAL')?.has(v));
  const premiumOk = requiredCars.every((v) => coverage.get('CAR_PREMIUM')?.has(v));

  if (shopType === 'BIKE') return bikeOk;
  if (shopType === 'CAR') return normalOk && premiumOk;
  return bikeOk && normalOk && premiumOk;
}

export function requiredMandatoryTypes(shopType: ShopType): ServiceType[] {
  if (shopType === 'BIKE') return ['BIKE_WASH'];
  if (shopType === 'CAR') return ['CAR_NORMAL', 'CAR_PREMIUM'];
  return ['BIKE_WASH', 'CAR_NORMAL', 'CAR_PREMIUM'];
}
