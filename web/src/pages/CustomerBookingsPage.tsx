import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { Alert, Button, Card, Spinner, StatusBadge } from '../components/ui';
import { listMyBookings } from '../lib/customerApi';
import { ApiError } from '../lib/apiClient';
import {
  bookingStatusMeta,
  formatIstDateTime,
  formatPaise,
  formatWaitRange,
  VEHICLE_LABELS,
} from '../lib/format';
import { ACTIVE_BOOKING_STATUSES } from '../lib/types';

type Scope = 'active' | 'history' | 'all';

const TABS: Array<{ value: Scope; label: string }> = [
  { value: 'active', label: 'Active' },
  { value: 'history', label: 'History' },
  { value: 'all', label: 'All' },
];

export function CustomerBookingsPage() {
  const [scope, setScope] = useState<Scope>('active');

  const bookingsQuery = useQuery({
    queryKey: ['bookings', 'mine', scope],
    queryFn: () => listMyBookings(scope, 0, 50),
    retry: false,
    // Poll every 15s only while tab is visible, and only on Active / All scopes with live bookings.
    refetchInterval: (query) => {
      if (scope === 'history') return false;
      const items = query.state.data?.items ?? [];
      return items.some((b) => ACTIVE_BOOKING_STATUSES.has(b.status)) ? 15_000 : false;
    },
    refetchIntervalInBackground: false,
  });

  const items = bookingsQuery.data?.items ?? [];
  const apiError = bookingsQuery.error instanceof ApiError ? bookingsQuery.error : null;

  return (
    <AppShell
      title="My bookings"
      description="Track active tokens, view start codes, and review past washes."
      actions={
        <Link
          to="/app"
          className="safora-btn-primary inline-flex min-h-[44px] items-center rounded-[11px] px-4 text-sm font-semibold no-underline"
        >
          Book a wash
        </Link>
      }
    >
      <div className="space-y-5">
        <div role="tablist" aria-label="Booking filter" className="inline-flex rounded-[11px] border border-[var(--line)] bg-white p-1">
          {TABS.map((tab) => {
            const selected = scope === tab.value;
            return (
              <button
                key={tab.value}
                type="button"
                role="tab"
                aria-selected={selected}
                onClick={() => setScope(tab.value)}
                className={`min-h-[40px] rounded-[8px] px-4 text-sm font-semibold transition-colors ${
                  selected ? 'bg-[var(--blue)] text-white' : 'text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                }`}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        {bookingsQuery.isLoading && (
          <Card className="flex flex-col items-center gap-3 py-10 text-center">
            <Spinner label="Loading bookings" />
            <p className="text-sm text-[var(--mut)]">Loading your bookings…</p>
          </Card>
        )}

        {bookingsQuery.isError && (
          <Card className="space-y-4">
            <Alert
              tone={apiError?.isWakingUp ? 'warning' : 'error'}
              title={apiError?.isWakingUp ? 'Server is waking up' : 'Could not load bookings'}
            >
              {apiError?.message ?? 'Please try again.'}
            </Alert>
            <Button onClick={() => void bookingsQuery.refetch()}>Try again</Button>
          </Card>
        )}

        {!bookingsQuery.isLoading && !bookingsQuery.isError && items.length === 0 && (
          <Card className="space-y-3 py-10 text-center">
            <h2 className="text-lg font-bold text-[var(--ink)]">
              {scope === 'active' ? 'No active bookings' : 'No bookings yet'}
            </h2>
            <p className="mx-auto max-w-md text-sm text-[var(--mut)]">
              {scope === 'active'
                ? 'Choose an approved wash shop to book a slot.'
                : 'Your booked washes and receipts will show here.'}
            </p>
            <div className="pt-1">
              <Link
                to="/app"
                className="safora-btn-primary inline-flex min-h-[44px] items-center justify-center rounded-[11px] px-5 text-sm font-semibold no-underline"
              >
                Browse shops
              </Link>
            </div>
          </Card>
        )}

        {!bookingsQuery.isLoading && !bookingsQuery.isError && items.length > 0 && (
          <div className="space-y-3">
            {items.map((booking) => {
              const meta = bookingStatusMeta(booking.status);
              const showStartCode =
                Boolean(booking.startCode) &&
                (booking.status === 'ACCEPTED' || booking.status === 'WAITING');

              return (
                <Link
                  key={booking.id}
                  to={`/app/bookings/${booking.id}`}
                  className="safora-card block p-4 no-underline transition-transform hover:-translate-y-0.5 sm:p-5"
                >
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        {booking.token && (
                          <span className="font-heading rounded-lg bg-[var(--sky-soft)] px-2.5 py-0.5 text-sm font-extrabold text-[var(--blue)]">
                            {booking.token}
                          </span>
                        )}
                        <h2 className="font-heading text-base font-bold text-[var(--ink)] sm:text-lg">
                          {booking.shopName ?? 'Wash shop'}
                        </h2>
                      </div>
                      <p className="text-sm text-[var(--mut)]">
                        {booking.serviceName ?? 'Wash service'} &middot; {VEHICLE_LABELS[booking.vehicleType]} (
                        {booking.vehicleNumber})
                      </p>
                      <p className="text-xs text-[var(--mut)]">{formatIstDateTime(booking.slotStart)} IST</p>
                    </div>

                    <div className="flex flex-col items-end gap-2">
                      <StatusBadge tone={meta.tone} label={meta.label} />
                      <span className="font-heading text-base font-extrabold text-[var(--ink)]">
                        {formatPaise(booking.pricePaise)}
                      </span>
                    </div>
                  </div>

                  {(showStartCode || (ACTIVE_BOOKING_STATUSES.has(booking.status) && booking.waitRangeMin)) && (
                    <div className="mt-3 flex flex-wrap items-center justify-between gap-2 border-t border-[var(--line)] pt-3 text-xs">
                      {booking.waitRangeMin ? (
                        <span className="font-semibold text-[var(--mut)]">
                          {formatWaitRange(booking.waitRangeMin)}
                          {booking.position !== null && ` · Position #${booking.position}`}
                        </span>
                      ) : (
                        <span />
                      )}
                      {showStartCode && (
                        <span className="rounded-lg border border-[#a6e7f0] bg-[#e9fafd] px-2.5 py-1 font-semibold text-[#0c6b7a]">
                          Start code: <strong className="font-heading tracking-widest">{booking.startCode}</strong>
                        </span>
                      )}
                    </div>
                  )}
                </Link>
              );
            })}
          </div>
        )}
      </div>
    </AppShell>
  );
}
