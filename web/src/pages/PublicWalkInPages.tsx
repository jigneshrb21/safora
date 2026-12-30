import { useMemo, useState, type FormEvent } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { WaveHeader } from '../components/WaveHeader';
import { SiteFooter } from '../components/SiteFooter';
import { Alert, Button, Card, Input, Spinner, StatusBadge } from '../components/ui';
import {
  cancelPublicTracking,
  createQrWalkIn,
  getPublicTracking,
  getShopDetail,
} from '../lib/customerApi';
import { ApiError } from '../lib/apiClient';
import {
  bookingStatusMeta,
  formatPaise,
  formatWaitRange,
  openStateMeta,
  VEHICLE_LABELS,
} from '../lib/format';
import { CANCELLABLE_BOOKING_STATUSES, FINAL_BOOKING_STATUSES, type VehicleType } from '../lib/types';

export function PublicWalkInPage() {
  const { shopId = '' } = useParams();
  const navigate = useNavigate();

  const shopQuery = useQuery({
    queryKey: ['public-shop', shopId],
    queryFn: () => getShopDetail(shopId),
    enabled: Boolean(shopId),
    retry: false,
  });

  const shop = shopQuery.data;
  const availableVehicleTypes = useMemo<VehicleType[]>(() => {
    if (!shop) return [];
    const set = new Set<VehicleType>();
    for (const svc of shop.services) {
      if (!svc.active) continue;
      for (const p of svc.prices) set.add(p.vehicleType);
    }
    return (['BIKE', 'HATCHBACK', 'SEDAN', 'SUV'] as VehicleType[]).filter((t) => set.has(t));
  }, [shop]);

  const [vehicleType, setVehicleType] = useState<VehicleType | ''>('');
  const [serviceId, setServiceId] = useState('');
  const [vehicleNumber, setVehicleNumber] = useState('');
  const [guestName, setGuestName] = useState('');
  const [guestPhone, setGuestPhone] = useState('');
  const [formError, setFormError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const effectiveVehicleType: VehicleType | '' =
    vehicleType && availableVehicleTypes.includes(vehicleType)
      ? vehicleType
      : (availableVehicleTypes[0] ?? '');

  const matchingServices = useMemo(() => {
    if (!shop || !effectiveVehicleType) return [];
    return shop.services.filter((s) => s.active && s.prices.some((p) => p.vehicleType === effectiveVehicleType));
  }, [shop, effectiveVehicleType]);

  const effectiveServiceId =
    serviceId && matchingServices.some((s) => s.id === serviceId)
      ? serviceId
      : (matchingServices[0]?.id ?? '');

  const activeService = matchingServices.find((s) => s.id === effectiveServiceId) ?? null;
  const activePrice = activeService?.prices.find((p) => p.vehicleType === effectiveVehicleType) ?? null;

  const walkInMutation = useMutation({
    mutationFn: (payload: {
      serviceId: string;
      vehicleType: VehicleType;
      vehicleNumber: string;
      guestName?: string;
      guestPhone: string;
    }) => createQrWalkIn(shopId, payload),
    onSuccess: (created) => {
      // Navigate straight to tracking link without saving the raw token in browser storage.
      navigate(`/track/${encodeURIComponent(created.trackingToken)}`, { replace: true });
    },
    onError: (err) => {
      if (err instanceof ApiError) {
        setFieldErrors(err.fields);
        setFormError(err.message);
      } else {
        setFormError('Could not submit walk-in request. Please try again.');
      }
    },
  });

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (walkInMutation.isPending) return;
    setFormError(null);

    const nextFields: Record<string, string> = {};
    if (!effectiveVehicleType) nextFields.vehicleType = 'Choose a vehicle type.';
    if (!vehicleNumber.trim()) nextFields.vehicleNumber = 'Enter your vehicle number.';
    if (!/^[0-9]{10}$/.test(guestPhone.trim())) nextFields.guestPhone = 'Must be a 10-digit number.';
    if (!effectiveServiceId) nextFields.serviceId = 'Choose a service.';
    if (Object.keys(nextFields).length > 0) {
      setFieldErrors(nextFields);
      return;
    }

    setFieldErrors({});
    walkInMutation.mutate({
      serviceId: effectiveServiceId,
      vehicleType: effectiveVehicleType as VehicleType,
      vehicleNumber: vehicleNumber.trim().toUpperCase(),
      guestName: guestName.trim() || undefined,
      guestPhone: guestPhone.trim(),
    });
  }

  const shopApiError = shopQuery.error instanceof ApiError ? shopQuery.error : null;

  return (
    <div className="flex min-h-svh flex-col bg-[var(--bg)]">
      <WaveHeader compact centered>
        <div className="space-y-2">
          <div className="flex justify-center">
            <StatusBadge tone="aqua" label="Counter QR walk-in" />
          </div>
          <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)]">
            {shop?.name ?? 'Join the walk-in queue'}
          </h1>
          <p className="mx-auto max-w-[40ch] text-sm text-[var(--mut)]">
            No account needed. Request a walk-in token and track it on your phone.
          </p>
        </div>
      </WaveHeader>

      <main className="relative z-10 mx-auto -mt-12 w-full max-w-md flex-1 px-5 pb-16">
        {shopQuery.isLoading && (
          <Card className="flex flex-col items-center gap-3 py-10 text-center">
            <Spinner label="Loading shop" />
            <p className="text-sm text-[var(--mut)]">Loading shop services…</p>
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
            <Button className="w-full" onClick={() => void shopQuery.refetch()}>
              Try again
            </Button>
          </Card>
        )}

        {shop && (
          <Card animated className="space-y-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <StatusBadge tone={openStateMeta(shop.openState).tone} label={openStateMeta(shop.openState).label} />
              <span className="text-xs font-semibold text-[var(--mut)]">{formatWaitRange(shop.waitRangeMin)}</span>
            </div>

            {shop.openState === 'CLOSED' ? (
              <Alert tone="warning" title="Shop is closed">
                This shop is not accepting new walk-in requests right now.
              </Alert>
            ) : (
              <form onSubmit={handleSubmit} noValidate className="space-y-4">
                {formError && <Alert tone="error">{formError}</Alert>}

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
                          onClick={() => setVehicleType(vt)}
                          className={`min-h-[44px] rounded-[11px] border px-3.5 text-sm font-semibold transition-colors ${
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
                </div>

                <Input
                  label="Vehicle number"
                  name="vehicleNumber"
                  placeholder="MH12XY9876"
                  maxLength={20}
                  value={vehicleNumber}
                  onChange={(e) => setVehicleNumber(e.target.value.toUpperCase())}
                  error={fieldErrors.vehicleNumber}
                />

                <div className="space-y-1.5">
                  <p className="text-sm font-semibold text-[var(--ink)]">Service</p>
                  <div className="grid gap-2">
                    {matchingServices.map((svc) => {
                      const price = svc.prices.find((p) => p.vehicleType === effectiveVehicleType);
                      const active = effectiveServiceId === svc.id;
                      return (
                        <button
                          key={svc.id}
                          type="button"
                          aria-pressed={active}
                          onClick={() => setServiceId(svc.id)}
                          className={`flex min-h-[52px] items-center justify-between gap-3 rounded-[11px] border px-3.5 py-2 text-left transition-colors ${
                            active
                              ? 'border-[var(--blue)] bg-[var(--sky-soft)] text-[var(--ink)]'
                              : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--bg)]'
                          }`}
                        >
                          <span className="text-sm font-semibold">{svc.name}</span>
                          {price && (
                            <span className="shrink-0 text-xs font-semibold text-[var(--mut)]">
                              {formatPaise(price.pricePaise)} &middot; {price.durationMin}m
                            </span>
                          )}
                        </button>
                      );
                    })}
                  </div>
                </div>

                <Input
                  label="Mobile number"
                  name="guestPhone"
                  type="tel"
                  inputMode="numeric"
                  maxLength={10}
                  placeholder="9876500000"
                  hint="Required for your walk-in request."
                  value={guestPhone}
                  onChange={(e) => setGuestPhone(e.target.value.replace(/[^0-9]/g, '').slice(0, 10))}
                  error={fieldErrors.guestPhone}
                />

                <Input
                  label="Your name (optional)"
                  name="guestName"
                  maxLength={120}
                  placeholder="Kiran"
                  value={guestName}
                  onChange={(e) => setGuestName(e.target.value)}
                />

                {activePrice && (
                  <p className="rounded-[12px] bg-[var(--sky-soft)] px-3.5 py-2.5 text-sm text-[var(--ink)]">
                    Total: <strong>{formatPaise(activePrice.pricePaise)}</strong> ({activePrice.durationMin} min,
                    GST-inclusive, pay at shop).
                  </p>
                )}

                <Button
                  type="submit"
                  className="w-full"
                  isLoading={walkInMutation.isPending}
                  disabled={walkInMutation.isPending || !effectiveServiceId}
                >
                  {walkInMutation.isPending ? 'Requesting…' : 'Request walk-in token'}
                </Button>
              </form>
            )}
          </Card>
        )}
      </main>

      <SiteFooter />
    </div>
  );
}

export function PublicTrackingPage() {
  const { trackingToken = '' } = useParams();
  const queryClient = useQueryClient();
  const [actionError, setActionError] = useState<string | null>(null);

  const trackQuery = useQuery({
    queryKey: ['public-tracking', trackingToken],
    queryFn: () => getPublicTracking(trackingToken),
    enabled: Boolean(trackingToken),
    retry: false,
    // Poll every 15s only while tab is visible, stopping on final statuses.
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      if (!status || FINAL_BOOKING_STATUSES.has(status)) return false;
      return 15_000;
    },
    refetchIntervalInBackground: false,
  });

  const cancelMutation = useMutation({
    mutationFn: () => cancelPublicTracking(trackingToken),
    onSuccess: () => {
      setActionError(null);
      void queryClient.invalidateQueries({ queryKey: ['public-tracking', trackingToken] });
    },
    onError: (err) => {
      setActionError(err instanceof ApiError ? err.message : 'Could not cancel request.');
    },
  });

  const data = trackQuery.data;
  const apiError = trackQuery.error instanceof ApiError ? trackQuery.error : null;
  const showStartCode = Boolean(
    data?.startCode && (data.status === 'ACCEPTED' || data.status === 'WAITING'),
  );
  const canCancel = Boolean(data && CANCELLABLE_BOOKING_STATUSES.has(data.status));

  return (
    <div className="flex min-h-svh flex-col bg-[var(--bg)]">
      <WaveHeader compact centered>
        <div className="space-y-2">
          <div className="flex justify-center">
            <StatusBadge tone="aqua" label="Live walk-in tracking" />
          </div>
          <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)]">
            {data?.token ? `Token ${data.token}` : 'Track your wash'}
          </h1>
          <p className="mx-auto max-w-[40ch] text-sm text-[var(--mut)]">
            {data?.shopName ?? 'Keep this link open to watch live updates.'}
          </p>
        </div>
      </WaveHeader>

      <main className="relative z-10 mx-auto -mt-12 w-full max-w-md flex-1 px-5 pb-16">
        {trackQuery.isLoading && (
          <Card className="flex flex-col items-center gap-3 py-10 text-center">
            <Spinner label="Loading tracking status" />
            <p className="text-sm text-[var(--mut)]">Checking live status…</p>
          </Card>
        )}

        {trackQuery.isError && (
          <Card className="space-y-4">
            <Alert
              tone={apiError?.isWakingUp ? 'warning' : 'error'}
              title={apiError?.isWakingUp ? 'Server is waking up' : 'Tracking link unavailable'}
            >
              {apiError?.message ?? 'Could not load this tracking link.'}
            </Alert>
            <Button className="w-full" onClick={() => void trackQuery.refetch()}>
              Try again
            </Button>
          </Card>
        )}

        {data && (
          <Card animated className="space-y-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <StatusBadge
                tone={bookingStatusMeta(data.status).tone}
                label={bookingStatusMeta(data.status).label}
              />
              {data.token && (
                <span className="font-heading rounded-lg bg-[var(--sky-soft)] px-3 py-1 text-lg font-extrabold text-[var(--blue)]">
                  {data.token}
                </span>
              )}
            </div>

            {showStartCode && (
              <div className="rounded-[16px] border border-[#a6e7f0] bg-[#e9fafd] p-4 text-center">
                <p className="text-xs font-semibold uppercase tracking-wide text-[#0c6b7a]">
                  Private 4-digit start code
                </p>
                <p
                  data-testid="public-start-code"
                  className="font-heading mt-1 text-4xl font-extrabold tracking-[0.22em] text-[var(--ink)]"
                >
                  {data.startCode}
                </p>
                <p className="mt-1 text-xs text-[var(--mut)]">Show this code when your wash starts.</p>
              </div>
            )}

            <dl className="space-y-2.5 text-sm">
              <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                <dt className="text-[var(--mut)]">Shop</dt>
                <dd className="font-semibold text-[var(--ink)]">{data.shopName}</dd>
              </div>
              <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                <dt className="text-[var(--mut)]">Vehicle</dt>
                <dd className="font-semibold text-[var(--ink)]">
                  {VEHICLE_LABELS[data.vehicleType]} &middot; {data.vehicleNumber}
                </dd>
              </div>
              {data.position !== null && (
                <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                  <dt className="text-[var(--mut)]">Queue position</dt>
                  <dd className="font-semibold text-[var(--ink)]">#{data.position}</dd>
                </div>
              )}
              {data.waitRangeMin && !FINAL_BOOKING_STATUSES.has(data.status) && (
                <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                  <dt className="text-[var(--mut)]">Estimated wait</dt>
                  <dd className="font-semibold text-[var(--ink)]">{formatWaitRange(data.waitRangeMin)}</dd>
                </div>
              )}
              <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                <dt className="text-[var(--mut)]">Amount (pay at shop)</dt>
                <dd className="font-heading text-lg font-extrabold text-[var(--ink)]">
                  {formatPaise(data.pricePaise)}
                </dd>
              </div>
            </dl>

            <a
              href={`tel:${data.shopPhone}`}
              className="inline-flex min-h-[44px] w-full items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
            >
              Call shop ({data.shopPhone})
            </a>

            {canCancel && (
              <div className="space-y-2 border-t border-[var(--line)] pt-4">
                {actionError && <Alert tone="error">{actionError}</Alert>}
                <Button
                  variant="danger"
                  className="w-full"
                  isLoading={cancelMutation.isPending}
                  disabled={cancelMutation.isPending}
                  onClick={() => cancelMutation.mutate()}
                >
                  {cancelMutation.isPending ? 'Cancelling…' : 'Cancel walk-in'}
                </Button>
              </div>
            )}
          </Card>
        )}
      </main>

      <SiteFooter />
    </div>
  );
}
