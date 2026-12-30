import { useMemo, useState, type FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { Alert, Button, Card, Input, Spinner, StatusBadge } from '../components/ui';
import { createOnlineBooking, getShopDetail, getShopSlots, listVehicles } from '../lib/customerApi';
import { ApiError } from '../lib/apiClient';
import {
  addDaysIsoDate,
  directionsUrl,
  formatDateLabel,
  formatIstTime,
  formatPaise,
  formatTimeHm,
  formatWaitRange,
  formatWeekday,
  openStateMeta,
  SERVICE_TYPE_LABELS,
  todayIstDate,
  VEHICLE_LABELS,
} from '../lib/format';
import type { ShopServiceItem, VehicleType } from '../lib/types';

function servicesForVehicle(services: ShopServiceItem[], vehicleType: VehicleType): ShopServiceItem[] {
  return services.filter((svc) => svc.active && svc.prices.some((p) => p.vehicleType === vehicleType));
}

export function CustomerShopDetailPage() {
  const { shopId = '' } = useParams();
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const shopQuery = useQuery({
    queryKey: ['shop', shopId],
    queryFn: () => getShopDetail(shopId),
    enabled: Boolean(shopId),
    retry: false,
  });

  const vehiclesQuery = useQuery({
    queryKey: ['vehicles'],
    queryFn: listVehicles,
    retry: false,
  });

  const dateOptions = useMemo(() => {
    const today = todayIstDate();
    return [0, 1, 2, 3].map((offset) => addDaysIsoDate(today, offset));
  }, []);

  const [selectedVehicleId, setSelectedVehicleId] = useState<string>('');
  const [vehicleType, setVehicleType] = useState<VehicleType | ''>('');
  const [vehicleNumber, setVehicleNumber] = useState('');
  const [serviceId, setServiceId] = useState('');
  const [selectedDate, setSelectedDate] = useState(dateOptions[0]);
  const [selectedSlotStart, setSelectedSlotStart] = useState('');
  const [formError, setFormError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const shop = shopQuery.data;
  const savedVehicles = vehiclesQuery.data?.items ?? [];

  const availableVehicleTypes = useMemo<VehicleType[]>(() => {
    if (!shop) return [];
    const set = new Set<VehicleType>();
    for (const svc of shop.services) {
      if (!svc.active) continue;
      for (const p of svc.prices) {
        set.add(p.vehicleType);
      }
    }
    return (['BIKE', 'HATCHBACK', 'SEDAN', 'SUV'] as VehicleType[]).filter((t) => set.has(t));
  }, [shop]);

  const effectiveVehicleType: VehicleType | '' =
    vehicleType && availableVehicleTypes.includes(vehicleType)
      ? vehicleType
      : (availableVehicleTypes[0] ?? '');

  const matchingServices = useMemo(() => {
    if (!shop || !effectiveVehicleType) return [];
    return servicesForVehicle(shop.services, effectiveVehicleType);
  }, [shop, effectiveVehicleType]);

  const effectiveServiceId =
    serviceId && matchingServices.some((s) => s.id === serviceId)
      ? serviceId
      : (matchingServices[0]?.id ?? '');

  const activeService = matchingServices.find((s) => s.id === effectiveServiceId) ?? null;
  const activePrice =
    activeService?.prices.find((p) => p.vehicleType === effectiveVehicleType) ?? null;

  const canBookOnline = Boolean(shop && shop.openState === 'OPEN' && shop.onlineBookingEnabled);

  const slotsQuery = useQuery({
    queryKey: ['shop-slots', shopId, effectiveServiceId, effectiveVehicleType, selectedDate],
    queryFn: () => getShopSlots(shopId, effectiveServiceId, effectiveVehicleType as VehicleType, selectedDate),
    enabled: Boolean(canBookOnline && shopId && effectiveServiceId && effectiveVehicleType && selectedDate),
    retry: false,
  });

  const bookMutation = useMutation({
    mutationFn: createOnlineBooking,
    onSuccess: (booking) => {
      void queryClient.invalidateQueries({ queryKey: ['bookings'] });
      navigate(`/app/bookings/${booking.id}`, { replace: true });
    },
    onError: (err) => {
      if (err instanceof ApiError) {
        setFieldErrors(err.fields);
        setFormError(err.message);
        if (err.code === 'SLOT_FULL') {
          setSelectedSlotStart('');
          void slotsQuery.refetch();
        }
      } else {
        setFormError('Could not submit booking. Please try again.');
      }
    },
  });

  function handleSelectSavedVehicle(id: string) {
    setSelectedVehicleId(id);
    setSelectedSlotStart('');
    const found = savedVehicles.find((v) => v.id === id);
    if (found) {
      setVehicleType(found.vehicleType);
      setVehicleNumber(found.number);
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (bookMutation.isPending) return;
    setFormError(null);

    const nextFields: Record<string, string> = {};
    const normalizedPlate = vehicleNumber.trim().toUpperCase();
    if (!effectiveVehicleType) {
      nextFields.vehicleType = 'Choose a vehicle type.';
    }
    if (!normalizedPlate) {
      nextFields.vehicleNumber = 'Enter your vehicle number.';
    }
    if (!effectiveServiceId) {
      nextFields.serviceId = 'Choose a service.';
    }
    if (!selectedSlotStart) {
      nextFields.slotStart = 'Select an available time slot.';
    }
    if (Object.keys(nextFields).length > 0) {
      setFieldErrors(nextFields);
      return;
    }

    setFieldErrors({});
    bookMutation.mutate({
      shopId,
      serviceId: effectiveServiceId,
      vehicleType: effectiveVehicleType as VehicleType,
      vehicleNumber: normalizedPlate,
      slotStart: selectedSlotStart,
    });
  }

  const shopApiError = shopQuery.error instanceof ApiError ? shopQuery.error : null;

  return (
    <AppShell
      title={shop?.name ?? 'Shop details'}
      description={shop ? `${shop.address}, ${shop.city} ${shop.pinCode}` : undefined}
      actions={
        <Link
          to="/app"
          className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
        >
          &larr; All shops
        </Link>
      }
    >
      {shopQuery.isLoading && (
        <Card className="flex flex-col items-center gap-3 py-10 text-center">
          <Spinner label="Loading shop details" />
          <p className="text-sm text-[var(--mut)]">Loading shop details…</p>
        </Card>
      )}

      {shopQuery.isError && (
        <Card className="space-y-4">
          <Alert
            tone={shopApiError?.isWakingUp ? 'warning' : 'error'}
            title={shopApiError?.isWakingUp ? 'Server is waking up' : 'Shop unavailable'}
          >
            {shopApiError?.message ?? 'Could not load this shop.'}
          </Alert>
          <Button onClick={() => void shopQuery.refetch()}>Try again</Button>
        </Card>
      )}

      {shop && (
        <div className="space-y-6">
          {/* Photos */}
          {shop.photos.length > 0 && (
            <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
              {shop.photos.map((photo) => (
                <div key={photo.id} className="overflow-hidden rounded-[16px] border border-[var(--line)] bg-white">
                  <img
                    src={photo.url}
                    alt={`${shop.name} photo`}
                    className="h-48 w-full object-cover"
                    loading="lazy"
                  />
                </div>
              ))}
            </div>
          )}

          {/* Status, wait, call & directions */}
          <Card className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
            <div className="space-y-2">
              <div className="flex flex-wrap items-center gap-2">
                <StatusBadge tone={openStateMeta(shop.openState).tone} label={openStateMeta(shop.openState).label} />
                <StatusBadge tone="aqua" label={formatWaitRange(shop.waitRangeMin)} />
                {!shop.onlineBookingEnabled && <StatusBadge tone="warn" label="Online booking paused" />}
              </div>
              <p className="text-sm text-[var(--mut)]">
                {shop.bays} {shop.bays === 1 ? 'washing bay' : 'washing bays'} &middot; Serves{' '}
                {shop.shopType === 'BOTH' ? 'bikes and cars' : shop.shopType === 'BIKE' ? 'bikes' : 'cars'}
              </p>
            </div>
            <div className="flex flex-wrap gap-2">
              <a
                href={`tel:${shop.phone}`}
                className="inline-flex min-h-[44px] items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
              >
                Call shop
              </a>
              <a
                href={directionsUrl(shop.latitude, shop.longitude)}
                target="_blank"
                rel="noreferrer"
                className="inline-flex min-h-[44px] items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
              >
                Directions
              </a>
            </div>
          </Card>

          <div className="grid gap-5 lg:grid-cols-5">
            {/* Services & Hours */}
            <div className="space-y-5 lg:col-span-2">
              <Card className="space-y-4">
                <h2 className="text-lg font-bold text-[var(--ink)]">Services &amp; rates</h2>
                <p className="text-xs text-[var(--mut)]">All prices are GST-inclusive and paid at the shop.</p>
                {shop.services.length === 0 ? (
                  <p className="text-sm text-[var(--mut)]">No active services listed.</p>
                ) : (
                  <div className="space-y-3">
                    {shop.services.map((svc) => (
                      <div key={svc.id} className="space-y-2 border-t border-[var(--line)] pt-3 first:border-t-0 first:pt-0">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <h3 className="text-sm font-bold text-[var(--ink)]">{svc.name}</h3>
                          <StatusBadge
                            tone={svc.type === 'CUSTOM' ? 'blue' : 'neutral'}
                            label={SERVICE_TYPE_LABELS[svc.type]}
                          />
                        </div>
                        {svc.description && <p className="text-xs text-[var(--mut)]">{svc.description}</p>}
                        <ul className="space-y-1 text-xs">
                          {svc.prices.map((p) => (
                            <li key={p.id} className="flex items-center justify-between text-[var(--ink)]">
                              <span>
                                {VEHICLE_LABELS[p.vehicleType]} ({p.durationMin} min)
                              </span>
                              <span className="font-semibold">{formatPaise(p.pricePaise)}</span>
                            </li>
                          ))}
                        </ul>
                      </div>
                    ))}
                  </div>
                )}
              </Card>

              <Card className="space-y-3">
                <h2 className="text-lg font-bold text-[var(--ink)]">Opening hours (IST)</h2>
                {shop.hours.length === 0 ? (
                  <p className="text-sm text-[var(--mut)]">Hours not listed.</p>
                ) : (
                  <dl className="space-y-1.5 text-sm">
                    {shop.hours.map((h) => (
                      <div key={h.weekday} className="flex justify-between border-t border-[var(--line)] pt-1.5 first:border-t-0 first:pt-0">
                        <dt className="text-[var(--mut)]">{formatWeekday(h.weekday)}</dt>
                        <dd className="font-semibold text-[var(--ink)]">
                          {h.closed ? 'Closed' : `${formatTimeHm(h.opensAt)} – ${formatTimeHm(h.closesAt)}`}
                        </dd>
                      </div>
                    ))}
                  </dl>
                )}
              </Card>
            </div>

            {/* Online Booking Form */}
            <div className="lg:col-span-3">
              <Card className="space-y-5">
                <h2 className="text-lg font-bold text-[var(--ink)]">Book a slot</h2>

                {!canBookOnline && (
                  <Alert tone="warning" title="Online booking unavailable">
                    {shop.openState === 'CLOSED'
                      ? 'This shop is currently closed for new bookings.'
                      : shop.openState === 'BUSY'
                        ? 'This shop is busy right now. Walk-ins are available at the counter.'
                        : 'Online booking is currently paused for this shop. You can still visit for a walk-in.'}
                  </Alert>
                )}

                {canBookOnline && (
                  <form onSubmit={handleSubmit} noValidate className="space-y-4">
                    {formError && <Alert tone="error">{formError}</Alert>}

                    {savedVehicles.length > 0 && (
                      <div className="space-y-1.5">
                        <label htmlFor="saved-vehicle" className="block text-sm font-semibold text-[var(--ink)]">
                          Saved vehicles
                        </label>
                        <select
                          id="saved-vehicle"
                          value={selectedVehicleId}
                          onChange={(e) => handleSelectSavedVehicle(e.target.value)}
                          className="min-h-[44px] w-full rounded-[11px] border border-[var(--line)] bg-white px-3.5 text-sm text-[var(--ink)]"
                        >
                          <option value="">Enter vehicle manually</option>
                          {savedVehicles.map((v) => (
                            <option key={v.id} value={v.id}>
                              {v.number} ({VEHICLE_LABELS[v.vehicleType]})
                            </option>
                          ))}
                        </select>
                      </div>
                    )}

                    <div className="space-y-1.5">
                      <p className="text-sm font-semibold text-[var(--ink)]">Vehicle type</p>
                      <div className="flex flex-wrap gap-2">
                        {availableVehicleTypes.map((vt) => {
                          const active = effectiveVehicleType === vt;
                          return (
                            <button
                              key={vt}
                              type="button"
                              aria-pressed={active}
                              onClick={() => {
                                setVehicleType(vt);
                                setSelectedVehicleId('');
                                setSelectedSlotStart('');
                              }}
                              className={`min-h-[44px] rounded-[11px] border px-4 text-sm font-semibold transition-colors ${
                                active
                                  ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                                  : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                              }`}
                            >
                              {VEHICLE_LABELS[vt]}
                            </button>
                          );
                        })}
                      </div>
                      {fieldErrors.vehicleType && (
                        <p role="alert" className="text-xs font-semibold text-[var(--danger)]">
                          {fieldErrors.vehicleType}
                        </p>
                      )}
                    </div>

                    <Input
                      label="Vehicle number"
                      name="vehicleNumber"
                      placeholder="MH12AB1234"
                      maxLength={20}
                      value={vehicleNumber}
                      onChange={(e) => setVehicleNumber(e.target.value.toUpperCase())}
                      error={fieldErrors.vehicleNumber}
                    />

                    <div className="space-y-1.5">
                      <p className="text-sm font-semibold text-[var(--ink)]">Service</p>
                      <div className="grid gap-2 sm:grid-cols-2">
                        {matchingServices.map((svc) => {
                          const price = svc.prices.find((p) => p.vehicleType === effectiveVehicleType);
                          const active = effectiveServiceId === svc.id;
                          return (
                            <button
                              key={svc.id}
                              type="button"
                              aria-pressed={active}
                              onClick={() => {
                                setServiceId(svc.id);
                                setSelectedSlotStart('');
                              }}
                              className={`flex min-h-[56px] flex-col items-start justify-center rounded-[11px] border px-3.5 py-2.5 text-left transition-colors ${
                                active
                                  ? 'border-[var(--blue)] bg-[var(--sky-soft)] text-[var(--ink)]'
                                  : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--bg)]'
                              }`}
                            >
                              <span className="text-sm font-semibold">{svc.name}</span>
                              {price && (
                                <span className="text-xs text-[var(--mut)]">
                                  {formatPaise(price.pricePaise)} &middot; {price.durationMin} min
                                </span>
                              )}
                            </button>
                          );
                        })}
                      </div>
                    </div>

                    <div className="space-y-1.5">
                      <p className="text-sm font-semibold text-[var(--ink)]">Date (IST)</p>
                      <div className="flex flex-wrap gap-2">
                        {dateOptions.map((d) => {
                          const active = selectedDate === d;
                          return (
                            <button
                              key={d}
                              type="button"
                              aria-pressed={active}
                              onClick={() => {
                                setSelectedDate(d);
                                setSelectedSlotStart('');
                              }}
                              className={`min-h-[44px] rounded-[11px] border px-3.5 text-sm font-semibold transition-colors ${
                                active
                                  ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                                  : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                              }`}
                            >
                              {formatDateLabel(d)}
                            </button>
                          );
                        })}
                      </div>
                    </div>

                    <div className="space-y-2">
                      <p className="text-sm font-semibold text-[var(--ink)]">Available start times</p>
                      {slotsQuery.isLoading && (
                        <div className="flex items-center gap-2 text-sm text-[var(--mut)]">
                          <Spinner size="sm" label="Loading slots" />
                          <span>Loading slots…</span>
                        </div>
                      )}
                      {slotsQuery.isError && (
                        <Alert tone="error">
                          {slotsQuery.error instanceof ApiError
                            ? slotsQuery.error.message
                            : 'Could not load slots.'}
                        </Alert>
                      )}
                      {!slotsQuery.isLoading && !slotsQuery.isError && (slotsQuery.data?.slots.length ?? 0) === 0 && (
                        <p className="text-sm text-[var(--mut)]">No slots available on this date.</p>
                      )}
                      {!slotsQuery.isLoading && !slotsQuery.isError && (slotsQuery.data?.slots.length ?? 0) > 0 && (
                        <div className="grid grid-cols-3 gap-2 sm:grid-cols-4">
                          {slotsQuery.data!.slots.map((slot) => {
                            const selected = selectedSlotStart === slot.start;
                            return (
                              <button
                                key={slot.start}
                                type="button"
                                disabled={!slot.available}
                                aria-pressed={selected}
                                onClick={() => setSelectedSlotStart(slot.start)}
                                className={`min-h-[44px] rounded-[11px] border px-2 text-xs font-semibold transition-colors disabled:cursor-not-allowed disabled:opacity-45 ${
                                  selected
                                    ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                                    : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                                }`}
                              >
                                {formatIstTime(slot.start)}
                              </button>
                            );
                          })}
                        </div>
                      )}
                      {fieldErrors.slotStart && (
                        <p role="alert" className="text-xs font-semibold text-[var(--danger)]">
                          {fieldErrors.slotStart}
                        </p>
                      )}
                    </div>

                    {activePrice && (
                      <div className="rounded-[14px] border border-[var(--line)] bg-[var(--sky-soft)] p-4">
                        <div className="flex items-center justify-between text-sm">
                          <span className="font-semibold text-[var(--ink)]">{activeService?.name}</span>
                          <span className="font-heading text-xl font-extrabold text-[var(--ink)]">
                            {formatPaise(activePrice.pricePaise)}
                          </span>
                        </div>
                        <p className="mt-1 text-xs text-[var(--mut)]">
                          {activePrice.durationMin} min wash &middot; GST-inclusive &middot; Pay directly at the shop.
                        </p>
                      </div>
                    )}

                    <Button
                      type="submit"
                      className="w-full"
                      isLoading={bookMutation.isPending}
                      disabled={bookMutation.isPending || !effectiveServiceId}
                    >
                      {bookMutation.isPending ? 'Booking…' : 'Confirm booking'}
                    </Button>
                  </form>
                )}
              </Card>
            </div>
          </div>
        </div>
      )}
    </AppShell>
  );
}
