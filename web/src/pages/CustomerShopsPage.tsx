import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { ShopMap } from '../components/ShopMap';
import { Alert, Button, Card, Input, Spinner, StatusBadge } from '../components/ui';
import { listShops } from '../lib/customerApi';
import { ApiError } from '../lib/apiClient';
import { formatPaise, formatWaitRange, openStateMeta, VEHICLE_LABELS } from '../lib/format';
import type { ShopSummary, VehicleType } from '../lib/types';

type SortOption = 'nearest' | 'cheapest' | 'shortest_wait';
type ViewMode = 'list' | 'map';

const VEHICLE_OPTIONS: Array<{ value: VehicleType | 'ALL'; label: string }> = [
  { value: 'ALL', label: 'All' },
  { value: 'BIKE', label: VEHICLE_LABELS.BIKE },
  { value: 'HATCHBACK', label: VEHICLE_LABELS.HATCHBACK },
  { value: 'SEDAN', label: VEHICLE_LABELS.SEDAN },
  { value: 'SUV', label: VEHICLE_LABELS.SUV },
];

const SORT_OPTIONS: Array<{ value: SortOption; label: string }> = [
  { value: 'nearest', label: 'Nearest' },
  { value: 'cheapest', label: 'Cheapest' },
  { value: 'shortest_wait', label: 'Shortest wait' },
];

function ShopCard({ shop }: { shop: ShopSummary }) {
  const openMeta = openStateMeta(shop.openState);
  const canBookOnline = shop.openState === 'OPEN' && shop.onlineBookingEnabled;

  return (
    <Link
      to={`/app/shops/${shop.id}`}
      className="safora-card group flex h-full flex-col overflow-hidden no-underline transition-transform hover:-translate-y-0.5"
    >
      <div className="relative h-40 w-full overflow-hidden bg-[var(--sky-soft)]">
        {shop.frontPhotoUrl ? (
          <img
            src={shop.frontPhotoUrl}
            alt={shop.name}
            className="h-full w-full object-cover"
            loading="lazy"
          />
        ) : (
          <div className="flex h-full items-center justify-center text-sm font-semibold text-[var(--mut)]">
            No photo yet
          </div>
        )}
      </div>

      <div className="flex flex-1 flex-col justify-between gap-3 p-4 sm:p-5">
        <div className="space-y-2">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <h2 className="font-heading text-lg font-bold text-[var(--ink)] group-hover:text-[var(--blue)]">
              {shop.name}
            </h2>
            <StatusBadge tone={openMeta.tone} label={openMeta.label} />
          </div>

          <p className="text-sm text-[var(--mut)]">
            {shop.city} &middot; {shop.pinCode}
            {shop.distanceKm !== null && ` · ${shop.distanceKm.toFixed(1)} km`}
          </p>

          <div className="flex flex-wrap items-center gap-2 text-xs font-semibold">
            <span className="rounded-full border border-[var(--line)] bg-[var(--bg)] px-2.5 py-1 text-[var(--ink)]">
              {formatWaitRange(shop.waitRangeMin)}
            </span>
            {!canBookOnline && shop.openState !== 'CLOSED' && (
              <span className="rounded-full border border-[var(--warn-line)] bg-[var(--warn-bg)] px-2.5 py-1 text-[var(--warn)]">
                Walk-in only
              </span>
            )}
          </div>
        </div>

        <div className="flex items-center justify-between border-t border-[var(--line)] pt-3 text-sm">
          <span className="text-[var(--mut)]">Starting rate</span>
          <span className="font-heading text-lg font-extrabold text-[var(--ink)]">
            {shop.startingPricePaise !== null ? formatPaise(shop.startingPricePaise) : 'View rates'}
          </span>
        </div>
      </div>
    </Link>
  );
}

export function CustomerShopsPage() {
  const [searchInput, setSearchInput] = useState('');
  const [appliedSearch, setAppliedSearch] = useState('');
  const [vehicle, setVehicle] = useState<VehicleType | 'ALL'>('ALL');
  const [sort, setSort] = useState<SortOption>('nearest');
  const [viewMode, setViewMode] = useState<ViewMode>('list');
  const [userLocation, setUserLocation] = useState<{ lat: number; lng: number } | null>(null);
  const [locating, setLocating] = useState(false);
  const [locationError, setLocationError] = useState<string | null>(null);

  const isPinSearch = /^[0-9]{6}$/.test(appliedSearch);
  const queryParams = {
    lat: userLocation?.lat,
    lng: userLocation?.lng,
    pinCode: isPinSearch ? appliedSearch : undefined,
    q: !isPinSearch && appliedSearch ? appliedSearch : undefined,
    vehicle: vehicle === 'ALL' ? undefined : vehicle,
    sort,
    page: 0,
    size: 50,
  };

  const shopsQuery = useQuery({
    queryKey: ['shops', queryParams],
    queryFn: () => listShops(queryParams),
    staleTime: 30_000,
    retry: false,
  });

  function handleSearchSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setAppliedSearch(searchInput.trim().slice(0, 100));
  }

  function handleUseLocation() {
    setLocationError(null);
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      setLocationError('Location is not available on this device. Search by area or PIN code instead.');
      return;
    }
    setLocating(true);
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setUserLocation({ lat: pos.coords.latitude, lng: pos.coords.longitude });
        setSort('nearest');
        setLocating(false);
      },
      () => {
        setLocationError('Could not access location. Search by area or PIN code instead.');
        setLocating(false);
      },
      { timeout: 10_000, maximumAge: 60_000 },
    );
  }

  const shops = shopsQuery.data?.items ?? [];
  const apiError = shopsQuery.error instanceof ApiError ? shopsQuery.error : null;

  return (
    <AppShell
      title="Find a wash"
      description="Browse approved car and bike wash shops, compare rates, and book a slot."
      actions={
        <div role="group" aria-label="View mode" className="inline-flex rounded-[11px] border border-[var(--line)] bg-white p-1">
          {(['list', 'map'] as const).map((mode) => {
            const active = viewMode === mode;
            return (
              <button
                key={mode}
                type="button"
                aria-pressed={active}
                onClick={() => setViewMode(mode)}
                className={`min-h-[40px] rounded-[8px] px-4 text-sm font-semibold transition-colors ${
                  active ? 'bg-[var(--blue)] text-white' : 'text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                }`}
              >
                {mode === 'list' ? 'List' : 'Map'}
              </button>
            );
          })}
        </div>
      }
    >
      <div className="space-y-5">
        {/* Search & Filters */}
        <Card className="space-y-4">
          <form onSubmit={handleSearchSubmit} className="flex flex-col gap-3 sm:flex-row sm:items-end">
            <div className="flex-1">
              <Input
                label="Search by area, shop name, or 6-digit PIN code"
                name="search"
                maxLength={100}
                placeholder="e.g. Pune, MG Road, or 411001"
                value={searchInput}
                onChange={(e) => setSearchInput(e.target.value)}
              />
            </div>
            <div className="flex gap-2">
              <Button type="submit" className="flex-1 sm:flex-none">
                Search
              </Button>
              {appliedSearch && (
                <Button
                  variant="secondary"
                  onClick={() => {
                    setSearchInput('');
                    setAppliedSearch('');
                  }}
                >
                  Clear
                </Button>
              )}
            </div>
          </form>

          <div className="flex flex-wrap items-center gap-2">
            <Button
              variant="secondary"
              isLoading={locating}
              disabled={locating}
              onClick={handleUseLocation}
            >
              {userLocation ? 'Location active' : 'Use my location'}
            </Button>
            {userLocation && (
              <Button variant="ghost" onClick={() => setUserLocation(null)}>
                Clear location
              </Button>
            )}
          </div>

          {locationError && <Alert tone="info">{locationError}</Alert>}

          <div className="grid gap-3 pt-1 sm:grid-cols-2">
            <div className="space-y-1.5">
              <p className="text-xs font-semibold uppercase tracking-wide text-[var(--mut)]">Vehicle</p>
              <div className="flex flex-wrap gap-2">
                {VEHICLE_OPTIONS.map((opt) => {
                  const active = vehicle === opt.value;
                  return (
                    <button
                      key={opt.value}
                      type="button"
                      aria-pressed={active}
                      onClick={() => setVehicle(opt.value)}
                      className={`min-h-[44px] rounded-[11px] border px-3.5 text-sm font-semibold transition-colors ${
                        active
                          ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                          : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                      }`}
                    >
                      {opt.label}
                    </button>
                  );
                })}
              </div>
            </div>

            <div className="space-y-1.5">
              <p className="text-xs font-semibold uppercase tracking-wide text-[var(--mut)]">Sort by</p>
              <div className="flex flex-wrap gap-2">
                {SORT_OPTIONS.map((opt) => {
                  const active = sort === opt.value;
                  return (
                    <button
                      key={opt.value}
                      type="button"
                      aria-pressed={active}
                      onClick={() => setSort(opt.value)}
                      className={`min-h-[44px] rounded-[11px] border px-3.5 text-sm font-semibold transition-colors ${
                        active
                          ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                          : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                      }`}
                    >
                      {opt.label}
                    </button>
                  );
                })}
              </div>
            </div>
          </div>
        </Card>

        {/* States */}
        {shopsQuery.isLoading && (
          <Card className="flex flex-col items-center gap-3 py-10 text-center">
            <Spinner label="Loading shops" />
            <p className="text-sm text-[var(--mut)]">Loading approved shops…</p>
          </Card>
        )}

        {shopsQuery.isError && (
          <Card className="space-y-4">
            <Alert
              tone={apiError?.isWakingUp ? 'warning' : 'error'}
              title={apiError?.isWakingUp ? 'Server is waking up' : 'Could not load shops'}
            >
              {apiError?.message ?? 'Please check your connection and try again.'}
            </Alert>
            <Button onClick={() => void shopsQuery.refetch()}>Try again</Button>
          </Card>
        )}

        {!shopsQuery.isLoading && !shopsQuery.isError && shops.length === 0 && (
          <Card className="space-y-2 py-10 text-center">
            <h2 className="text-lg font-bold text-[var(--ink)]">No approved shops found</h2>
            <p className="mx-auto max-w-md text-sm text-[var(--mut)]">
              Try clearing your search or vehicle filter, or check back as more wash shops join Safora.
            </p>
          </Card>
        )}

        {!shopsQuery.isLoading && !shopsQuery.isError && shops.length > 0 && viewMode === 'map' && (
          <ShopMap shops={shops} userLocation={userLocation} />
        )}

        {!shopsQuery.isLoading && !shopsQuery.isError && shops.length > 0 && viewMode === 'list' && (
          <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
            {shops.map((shop) => (
              <ShopCard key={shop.id} shop={shop} />
            ))}
          </div>
        )}
      </div>
    </AppShell>
  );
}
