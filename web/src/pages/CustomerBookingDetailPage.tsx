import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { Alert, Button, Card, Input, Spinner, StatusBadge } from '../components/ui';
import { cancelBooking, getBookingDetail } from '../lib/customerApi';
import { ApiError } from '../lib/apiClient';
import {
  bookingStatusMeta,
  formatIstDateTime,
  formatPaise,
  formatWaitRange,
  VEHICLE_LABELS,
} from '../lib/format';
import { CANCELLABLE_BOOKING_STATUSES, FINAL_BOOKING_STATUSES } from '../lib/types';

export function CustomerBookingDetailPage() {
  const { bookingId = '' } = useParams();
  const queryClient = useQueryClient();
  const [reason, setReason] = useState('');
  const [actionError, setActionError] = useState<string | null>(null);

  const detailQuery = useQuery({
    queryKey: ['booking', bookingId],
    queryFn: () => getBookingDetail(bookingId),
    enabled: Boolean(bookingId),
    retry: false,
    // Poll every 15s only while tab is visible, stopping once booking reaches a final state.
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      if (!status || FINAL_BOOKING_STATUSES.has(status)) return false;
      return 15_000;
    },
    refetchIntervalInBackground: false,
  });

  const cancelMutation = useMutation({
    mutationFn: (cancelReason: string) => cancelBooking(bookingId, cancelReason.trim() || undefined),
    onSuccess: (updated) => {
      setActionError(null);
      queryClient.setQueryData(['booking', bookingId], updated);
      void queryClient.invalidateQueries({ queryKey: ['bookings'] });
    },
    onError: (err) => {
      setActionError(err instanceof ApiError ? err.message : 'Could not cancel booking.');
    },
  });

  const booking = detailQuery.data;
  const apiError = detailQuery.error instanceof ApiError ? detailQuery.error : null;
  const canCancel = Boolean(booking && CANCELLABLE_BOOKING_STATUSES.has(booking.status));
  const showStartCode = Boolean(
    booking?.startCode && (booking.status === 'ACCEPTED' || booking.status === 'WAITING'),
  );

  return (
    <AppShell
      title={booking?.token ? `Token ${booking.token}` : 'Booking details'}
      description={booking?.shopName ?? undefined}
      actions={
        <Link
          to="/app/bookings"
          className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
        >
          &larr; My bookings
        </Link>
      }
    >
      {detailQuery.isLoading && (
        <Card className="flex flex-col items-center gap-3 py-10 text-center">
          <Spinner label="Loading booking" />
          <p className="text-sm text-[var(--mut)]">Loading booking details…</p>
        </Card>
      )}

      {detailQuery.isError && (
        <Card className="space-y-4">
          <Alert
            tone={apiError?.isWakingUp ? 'warning' : 'error'}
            title={apiError?.isWakingUp ? 'Server is waking up' : 'Booking unavailable'}
          >
            {apiError?.message ?? 'Could not load this booking.'}
          </Alert>
          <Button onClick={() => void detailQuery.refetch()}>Try again</Button>
        </Card>
      )}

      {booking && (
        <div className="grid gap-5 lg:grid-cols-5">
          <div className="space-y-5 lg:col-span-3">
            <Card className="space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <StatusBadge
                  tone={bookingStatusMeta(booking.status).tone}
                  label={bookingStatusMeta(booking.status).label}
                />
                {booking.token && (
                  <span className="font-heading rounded-lg bg-[var(--sky-soft)] px-3 py-1 text-lg font-extrabold text-[var(--blue)]">
                    {booking.token}
                  </span>
                )}
              </div>

              {showStartCode && (
                <div className="rounded-[16px] border border-[#a6e7f0] bg-[#e9fafd] p-4 text-center">
                  <p className="text-xs font-semibold uppercase tracking-wide text-[#0c6b7a]">
                    Private 4-digit start code
                  </p>
                  <p
                    data-testid="start-code"
                    className="font-heading mt-1 text-4xl font-extrabold tracking-[0.22em] text-[var(--ink)]"
                  >
                    {booking.startCode}
                  </p>
                  <p className="mt-1 text-xs text-[var(--mut)]">
                    Share this code at the shop only when your wash is ready to start.
                  </p>
                </div>
              )}

              <dl className="space-y-2.5 text-sm">
                <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                  <dt className="text-[var(--mut)]">Shop</dt>
                  <dd className="text-right font-semibold text-[var(--ink)]">{booking.shopName ?? 'Wash shop'}</dd>
                </div>
                <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                  <dt className="text-[var(--mut)]">Service</dt>
                  <dd className="text-right font-semibold text-[var(--ink)]">
                    {booking.serviceName ?? 'Wash service'} ({booking.durationMin} min)
                  </dd>
                </div>
                <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                  <dt className="text-[var(--mut)]">Vehicle</dt>
                  <dd className="text-right font-semibold text-[var(--ink)]">
                    {VEHICLE_LABELS[booking.vehicleType]} &middot; {booking.vehicleNumber}
                  </dd>
                </div>
                <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                  <dt className="text-[var(--mut)]">Slot (IST)</dt>
                  <dd className="text-right font-semibold text-[var(--ink)]">
                    {formatIstDateTime(booking.slotStart)}
                  </dd>
                </div>
                {booking.position !== null && (
                  <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                    <dt className="text-[var(--mut)]">Queue position</dt>
                    <dd className="text-right font-semibold text-[var(--ink)]">#{booking.position}</dd>
                  </div>
                )}
                {booking.waitRangeMin && !FINAL_BOOKING_STATUSES.has(booking.status) && (
                  <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                    <dt className="text-[var(--mut)]">Estimated wait</dt>
                    <dd className="text-right font-semibold text-[var(--ink)]">
                      {formatWaitRange(booking.waitRangeMin)}
                    </dd>
                  </div>
                )}
                <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                  <dt className="text-[var(--mut)]">Total (GST-inclusive)</dt>
                  <dd className="font-heading text-lg font-extrabold text-[var(--ink)]">
                    {formatPaise(booking.pricePaise)}
                  </dd>
                </div>
                {booking.paidMode && (
                  <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                    <dt className="text-[var(--mut)]">Paid via</dt>
                    <dd className="font-semibold text-[var(--ok)]">{booking.paidMode}</dd>
                  </div>
                )}
                {booking.cancelReason && (
                  <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2.5">
                    <dt className="text-[var(--mut)]">Cancel reason</dt>
                    <dd className="text-right font-semibold text-[var(--ink)]">{booking.cancelReason}</dd>
                  </div>
                )}
              </dl>

              {booking.shopPhone && (
                <div className="pt-1">
                  <a
                    href={`tel:${booking.shopPhone}`}
                    className="inline-flex min-h-[44px] w-full items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
                  >
                    Call shop ({booking.shopPhone})
                  </a>
                </div>
              )}
            </Card>

            {canCancel && (
              <Card className="space-y-4">
                <h2 className="text-base font-bold text-[var(--ink)]">Cancel booking</h2>
                {actionError && <Alert tone="error">{actionError}</Alert>}
                <Input
                  label="Reason (optional)"
                  name="cancelReason"
                  placeholder="Running late"
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                />
                <Button
                  variant="danger"
                  className="w-full"
                  isLoading={cancelMutation.isPending}
                  disabled={cancelMutation.isPending}
                  onClick={() => cancelMutation.mutate(reason)}
                >
                  {cancelMutation.isPending ? 'Cancelling…' : 'Cancel booking'}
                </Button>
              </Card>
            )}
          </div>

          <div className="lg:col-span-2">
            <Card className="space-y-3">
              <h2 className="text-base font-bold text-[var(--ink)]">Updates</h2>
              {(!booking.events || booking.events.length === 0) ? (
                <p className="text-sm text-[var(--mut)]">No updates yet.</p>
              ) : (
                <ol className="space-y-3">
                  {booking.events.map((ev) => (
                    <li key={ev.id} className="border-t border-[var(--line)] pt-2.5 text-sm first:border-t-0 first:pt-0">
                      <p className="font-semibold text-[var(--ink)]">{ev.note ?? ev.toStatus}</p>
                      <p className="text-xs text-[var(--mut)]">{formatIstDateTime(ev.createdAt)} IST</p>
                    </li>
                  ))}
                </ol>
              )}
            </Card>
          </div>
        </div>
      )}
    </AppShell>
  );
}
