import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuth } from '../auth/AuthContext';
import { AppShell } from '../components/AppShell';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { PartnerStatusBanner } from '../components/PartnerStatusBanner';
import { QrPrintCard } from '../components/QrPrintCard';
import { Alert, Button, Card, Input, StatusBadge } from '../components/ui';
import { ApiError } from '../lib/apiClient';
import { getShopDetail } from '../lib/customerApi';
import {
  BOOKING_SOURCE_LABELS,
  bookingStatusMeta,
  formatIstTime,
  formatPaise,
  openStateMeta,
  PAID_MODE_LABELS,
  VEHICLE_LABELS,
} from '../lib/format';
import {
  acceptBooking,
  arriveBooking,
  correctBookingVehicle,
  createStaffWalkIn,
  doneBooking,
  getShopQr,
  getShopQueue,
  listMyShops,
  noShowBooking,
  paidBooking,
  partnerCancelBooking,
  rejectBooking,
  startBooking,
  updateShopOpenState,
} from '../lib/partnerApi';
import type { Booking, PaidMode, ShopOpenState, ShopStatus, VehicleType } from '../lib/types';

type QueueTab = 'requests' | 'accepted' | 'waiting' | 'washing' | 'done';

const TAB_LABELS: { id: QueueTab; label: string }[] = [
  { id: 'requests', label: 'Requests' },
  { id: 'accepted', label: 'Accepted' },
  { id: 'waiting', label: 'Waiting' },
  { id: 'washing', label: 'Washing' },
  { id: 'done', label: 'Done' },
];

type ActiveDialog =
  | { kind: 'reject'; booking: Booking }
  | { kind: 'cancel'; booking: Booking }
  | { kind: 'noShow'; booking: Booking }
  | { kind: 'start'; booking: Booking }
  | { kind: 'paid'; booking: Booking }
  | { kind: 'vehicle'; booking: Booking }
  | { kind: 'walkIn' }
  | null;

export function PartnerQueuePage() {
  const { user } = useAuth();
  const queryClient = useQueryClient();
  const isOwner = user?.role === 'OWNER';

  const [tab, setTab] = useState<QueueTab>('requests');
  const [busyId, setBusyId] = useState<string | null>(null);
  const [openStateBusy, setOpenStateBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [actionNotice, setActionNotice] = useState<string | null>(null);
  const [dialog, setDialog] = useState<ActiveDialog>(null);
  const [showQr, setShowQr] = useState(false);
  const [qrUrl, setQrUrl] = useState<string | null>(null);
  const [qrLoading, setQrLoading] = useState(false);

  // Dialog form state
  const [reason, setReason] = useState('');
  const [startCode, setStartCode] = useState('');
  const [bypassMode, setBypassMode] = useState(false);
  const [bypassConfirmed, setBypassConfirmed] = useState(false);
  const [vehicleType, setVehicleType] = useState<VehicleType>('HATCHBACK');
  const [vehicleConfirmed, setVehicleConfirmed] = useState(false);
  const [walkInServiceId, setWalkInServiceId] = useState('');
  const [walkInVehicleType, setWalkInVehicleType] = useState<VehicleType>('HATCHBACK');
  const [walkInVehicleNumber, setWalkInVehicleNumber] = useState('');
  const [walkInName, setWalkInName] = useState('');
  const [walkInPhone, setWalkInPhone] = useState('');

  const mineQuery = useQuery({
    queryKey: ['partner', 'shops', 'mine'],
    queryFn: listMyShops,
  });

  const shop = mineQuery.data?.items[0] ?? null;
  const shopId = shop?.id ?? null;

  const queueQuery = useQuery({
    queryKey: ['partner', 'queue', shopId],
    queryFn: () => getShopQueue(shopId!),
    enabled: Boolean(shopId),
    refetchInterval: 15_000,
    refetchIntervalInBackground: false,
  });

  const shopDetailQuery = useQuery({
    queryKey: ['shop', shopId, 'walk-in-services'],
    queryFn: () => getShopDetail(shopId!),
    enabled: Boolean(shopId && shop?.status === 'APPROVED' && dialog?.kind === 'walkIn'),
  });

  function resetDialogState() {
    setDialog(null);
    setReason('');
    setStartCode('');
    setBypassMode(false);
    setBypassConfirmed(false);
    setVehicleConfirmed(false);
    setWalkInVehicleNumber('');
    setWalkInName('');
    setWalkInPhone('');
  }

  async function refreshQueue() {
    if (!shopId) return;
    await queryClient.invalidateQueries({ queryKey: ['partner', 'queue', shopId] });
  }

  async function runBookingAction(bookingId: string, fn: () => Promise<unknown>, successMessage: string) {
    setActionError(null);
    setActionNotice(null);
    setBusyId(bookingId);
    try {
      await fn();
      setActionNotice(successMessage);
      resetDialogState();
      await refreshQueue();
    } catch (err) {
      setActionError(
        err instanceof ApiError ? err.message : 'Action failed. Please try again.',
      );
    } finally {
      setBusyId(null);
    }
  }

  async function handleOpenState(next: ShopOpenState) {
    if (!shopId || openStateBusy || queueQuery.data?.openState === next) return;
    setActionError(null);
    setActionNotice(null);
    setOpenStateBusy(true);
    try {
      await updateShopOpenState(shopId, next);
      await Promise.all([
        refreshQueue(),
        queryClient.invalidateQueries({ queryKey: ['partner', 'shops', 'mine'] }),
      ]);
      setActionNotice(`Shop set to ${openStateMeta(next).label}.`);
    } catch (err) {
      setActionError(
        err instanceof ApiError ? err.message : 'Could not update shop status. Please try again.',
      );
    } finally {
      setOpenStateBusy(false);
    }
  }

  async function handleOpenQr() {
    if (!shopId) return;
    setActionError(null);
    setQrLoading(true);
    try {
      const res = await getShopQr(shopId);
      setQrUrl(res.walkInUrl);
      setShowQr(true);
    } catch (err) {
      setActionError(
        err instanceof ApiError ? err.message : 'Could not load counter QR link. Please try again.',
      );
    } finally {
      setQrLoading(false);
    }
  }

  function openStartDialog(booking: Booking) {
    setActionError(null);
    setStartCode('');
    setReason('');
    setBypassMode(false);
    setBypassConfirmed(false);
    setDialog({ kind: 'start', booking });
  }

  function openVehicleDialog(booking: Booking) {
    setActionError(null);
    setVehicleType(booking.vehicleType);
    setVehicleConfirmed(false);
    setReason('');
    setDialog({ kind: 'vehicle', booking });
  }

  async function handleWalkInSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!shopId) return;
    const services = shopDetailQuery.data?.services ?? [];
    const activeService = services.find((s) => s.id === walkInServiceId) ?? services[0];
    if (!activeService) {
      setActionError('Choose a service for this walk-in.');
      return;
    }
    const chosenVehicle = activeService.prices.some((p) => p.vehicleType === walkInVehicleType)
      ? walkInVehicleType
      : activeService.prices[0]?.vehicleType;
    if (!chosenVehicle) {
      setActionError('No price is configured for that service.');
      return;
    }
    if (!walkInVehicleNumber.trim()) {
      setActionError('Enter the vehicle number.');
      return;
    }
    if (walkInPhone.trim() && !/^[0-9]{10}$/.test(walkInPhone.trim())) {
      setActionError('Guest phone must be 10 digits or left empty.');
      return;
    }

    await runBookingAction(
      'walk-in',
      () =>
        createStaffWalkIn(shopId, {
          serviceId: activeService.id,
          vehicleType: chosenVehicle,
          vehicleNumber: walkInVehicleNumber.trim().toUpperCase(),
          guestName: walkInName.trim() || undefined,
          guestPhone: walkInPhone.trim() || undefined,
        }),
      'Walk-in added to Waiting queue.',
    );
    setTab('waiting');
  }

  if (mineQuery.isLoading) {
    return (
      <AppShell title="Live queue" description="Loading your shop workspace...">
        <Card className="space-y-3" aria-busy="true">
          <div className="h-6 w-44 animate-pulse rounded bg-[var(--sky-soft)]" />
          <div className="h-24 w-full animate-pulse rounded bg-[var(--sky-soft)]" />
        </Card>
      </AppShell>
    );
  }

  if (mineQuery.isError) {
    return (
      <AppShell title="Live queue">
        <Alert tone="error" title="Could not load shop">
          <div className="space-y-2">
            <p>{mineQuery.error instanceof ApiError ? mineQuery.error.message : 'Please try again.'}</p>
            <Button type="button" variant="secondary" onClick={() => void mineQuery.refetch()}>
              Try again
            </Button>
          </div>
        </Alert>
      </AppShell>
    );
  }

  if (!shop) {
    return (
      <AppShell
        title="Partner workspace"
        description={isOwner ? 'Set up your shop to start taking bookings.' : 'Waiting for shop assignment.'}
      >
        <Card className="space-y-4 text-center">
          <h2 className="text-lg font-bold text-[var(--ink)]">
            {isOwner ? 'No shop registered yet' : 'No active shop assigned'}
          </h2>
          <p className="mx-auto max-w-md text-sm text-[var(--mut)]">
            {isOwner
              ? 'Complete the 5-step registration wizard with your map pin, hours, rates, front photo, and address proof.'
              : 'Ask your shop owner to add your phone number to their shop team.'}
          </p>
          {isOwner && (
            <div>
              <Link
                to="/partner/onboarding"
                className="safora-btn-primary inline-flex min-h-[48px] items-center justify-center rounded-[11px] px-6 text-sm font-semibold no-underline"
              >
                Register your shop
              </Link>
            </div>
          )}
        </Card>
      </AppShell>
    );
  }

  const queue = queueQuery.data;
  const shopStatus: ShopStatus = shop.status;
  const currentOpenState = queue?.openState ?? shop.openState;
  const listByTab: Record<QueueTab, Booking[]> = {
    requests: queue?.requests ?? [],
    accepted: queue?.accepted ?? [],
    waiting: queue?.waiting ?? [],
    washing: queue?.washing ?? [],
    done: queue?.done ?? [],
  };
  const visibleItems = listByTab[tab];
  const openMeta = openStateMeta(currentOpenState);
  const services = shopDetailQuery.data?.services ?? [];
  const selectedWalkInService = services.find((s) => s.id === walkInServiceId) ?? services[0] ?? null;

  return (
    <AppShell
      title={shop.name}
      description={`${shop.bays} bay${shop.bays === 1 ? '' : 's'} · Auto-refreshes every 15s while open`}
      actions={
        <div className="flex flex-wrap gap-2">
          <Button
            type="button"
            variant="secondary"
            isLoading={qrLoading}
            onClick={() => void handleOpenQr()}
          >
            Counter QR
          </Button>
          <Button
            type="button"
            disabled={shopStatus !== 'APPROVED' || currentOpenState === 'CLOSED'}
            onClick={() => {
              setActionError(null);
              setDialog({ kind: 'walkIn' });
            }}
          >
            + Add walk-in
          </Button>
        </div>
      }
    >
      <div className="space-y-4">
        <PartnerStatusBanner
          status={shopStatus}
          reason={shop.latestStatusReason}
          showAction={isOwner && (shopStatus === 'PENDING' || shopStatus === 'REJECTED')}
        />

        {/* Open / Busy / Closed Controls (allowed for Owner and active Staff) */}
        <Card className="space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <span className="text-sm font-bold text-[var(--ink)]">Shop status</span>
              <StatusBadge tone={openMeta.tone} label={openMeta.label} />
            </div>
            <Button
              type="button"
              variant="secondary"
              className="!min-h-[44px] !px-3.5 !text-xs"
              isLoading={queueQuery.isFetching}
              onClick={() => void queueQuery.refetch()}
            >
              Refresh
            </Button>
          </div>
          <div className="grid grid-cols-3 gap-2" role="group" aria-label="Set shop open state">
            {(['OPEN', 'BUSY', 'CLOSED'] as ShopOpenState[]).map((state) => {
              const active = currentOpenState === state;
              const label = state === 'OPEN' ? 'Open' : state === 'BUSY' ? 'Busy' : 'Closed';
              return (
                <button
                  key={state}
                  type="button"
                  disabled={openStateBusy}
                  aria-pressed={active}
                  onClick={() => void handleOpenState(state)}
                  className={`min-h-[48px] rounded-[12px] border text-sm font-bold transition-colors disabled:opacity-60 ${
                    active
                      ? state === 'OPEN'
                        ? 'border-[var(--ok)] bg-[var(--ok-bg)] text-[var(--ok)]'
                        : state === 'BUSY'
                          ? 'border-[var(--warn)] bg-[var(--warn-bg)] text-[var(--warn)]'
                          : 'border-[var(--danger)] bg-[var(--danger-bg)] text-[var(--danger)]'
                      : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                  }`}
                >
                  {label}
                </button>
              );
            })}
          </div>
          <p className="text-xs text-[var(--mut)]">
            Busy pauses new online bookings (walk-ins still allowed). Closed stops new requests while you finish today&apos;s queue.
          </p>
        </Card>

        {queue && !queue.onlineBookingEnabled && shopStatus === 'APPROVED' && (
          <Alert tone="warning" title="Online bookings paused">
            Your fee period is not active. QR and staff walk-ins keep working normally.
          </Alert>
        )}

        {actionError && <Alert tone="error">{actionError}</Alert>}
        {actionNotice && <Alert tone="success">{actionNotice}</Alert>}

        {/* Queue tabs */}
        <div className="grid grid-cols-3 gap-1.5 sm:grid-cols-5 sm:gap-2" role="tablist" aria-label="Queue sections">
          {TAB_LABELS.map(({ id, label }) => {
            const count = listByTab[id].length;
            const active = tab === id;
            return (
              <button
                key={id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => setTab(id)}
                className={`min-h-[48px] rounded-[12px] border px-2 py-2 text-center text-xs font-bold transition-colors sm:text-sm ${
                  active
                    ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                    : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                }`}
              >
                {label} ({count})
              </button>
            );
          })}
        </div>

        {/* Queue list */}
        {queueQuery.isLoading ? (
          <Card className="space-y-3" aria-busy="true">
            <div className="h-20 w-full animate-pulse rounded bg-[var(--sky-soft)]" />
            <div className="h-20 w-full animate-pulse rounded bg-[var(--sky-soft)]" />
          </Card>
        ) : queueQuery.isError ? (
          <Alert tone="error" title="Could not load queue">
            <div className="space-y-2">
              <p>{queueQuery.error instanceof ApiError ? queueQuery.error.message : 'Please try again.'}</p>
              <Button type="button" variant="secondary" onClick={() => void queueQuery.refetch()}>
                Try again
              </Button>
            </div>
          </Alert>
        ) : visibleItems.length === 0 ? (
          <Card className="py-10 text-center text-sm text-[var(--mut)]">
            No bookings in <strong>{TAB_LABELS.find((t) => t.id === tab)?.label}</strong> right now.
          </Card>
        ) : (
          <div className="space-y-3">
            {visibleItems.map((b) => {
              const sMeta = bookingStatusMeta(b.status);
              const isBusy = busyId === b.id;
              return (
                <Card key={b.id} className="space-y-3">
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        {b.token && (
                          <span className="rounded-lg bg-[var(--ink)] px-2.5 py-1 text-sm font-extrabold text-white tabular-nums">
                            {b.token}
                          </span>
                        )}
                        <h3 className="text-lg font-extrabold text-[var(--ink)]">{b.vehicleNumber}</h3>
                        <StatusBadge tone={sMeta.tone} label={sMeta.label} />
                      </div>
                      <p className="text-sm font-medium text-[var(--ink)]">
                        {b.serviceName ?? 'Wash service'} · {VEHICLE_LABELS[b.vehicleType]} ·{' '}
                        <span className="tabular-nums">{formatPaise(b.pricePaise)}</span> · {b.durationMin} min
                      </p>
                      <p className="text-xs text-[var(--mut)]">
                        {BOOKING_SOURCE_LABELS[b.source]} · Slot {formatIstTime(b.slotStart)}
                        {b.guestName ? ` · ${b.guestName}` : ''}
                        {b.guestPhone ? ` · ${b.guestPhone}` : ''}
                      </p>
                    </div>
                  </div>

                  {/* Big mobile-first actions */}
                  <div className="grid grid-cols-1 gap-2 sm:flex sm:flex-wrap">
                    {b.status === 'REQUESTED' && (
                      <>
                        <Button
                          type="button"
                          className="min-h-[48px] sm:min-w-[120px]"
                          isLoading={isBusy}
                          disabled={shopStatus !== 'APPROVED'}
                          onClick={() =>
                            void runBookingAction(
                              b.id,
                              () => acceptBooking(b.id),
                              'Booking accepted.',
                            )
                          }
                        >
                          Accept
                        </Button>
                        <Button
                          type="button"
                          variant="danger"
                          className="min-h-[48px]"
                          disabled={isBusy}
                          onClick={() => {
                            setReason('');
                            setDialog({ kind: 'reject', booking: b });
                          }}
                        >
                          Reject
                        </Button>
                        <Button
                          type="button"
                          variant="secondary"
                          className="min-h-[48px]"
                          disabled={isBusy}
                          onClick={() => openVehicleDialog(b)}
                        >
                          Correct vehicle
                        </Button>
                      </>
                    )}

                    {b.status === 'ACCEPTED' && (
                      <>
                        <Button
                          type="button"
                          className="min-h-[48px]"
                          isLoading={isBusy}
                          onClick={() =>
                            void runBookingAction(
                              b.id,
                              () => arriveBooking(b.id),
                              'Marked as arrived (Waiting).',
                            )
                          }
                        >
                          Arrive
                        </Button>
                        <Button
                          type="button"
                          variant="secondary"
                          className="min-h-[48px]"
                          disabled={isBusy}
                          onClick={() => openStartDialog(b)}
                        >
                          Start wash
                        </Button>
                        <Button
                          type="button"
                          variant="danger"
                          className="min-h-[48px]"
                          disabled={isBusy}
                          onClick={() => {
                            setReason('');
                            setDialog({ kind: 'noShow', booking: b });
                          }}
                        >
                          No-show
                        </Button>
                        <Button
                          type="button"
                          variant="secondary"
                          className="min-h-[48px]"
                          disabled={isBusy}
                          onClick={() => openVehicleDialog(b)}
                        >
                          Correct vehicle
                        </Button>
                        <Button
                          type="button"
                          variant="danger"
                          className="min-h-[48px]"
                          disabled={isBusy}
                          onClick={() => {
                            setReason('');
                            setDialog({ kind: 'cancel', booking: b });
                          }}
                        >
                          Cancel
                        </Button>
                      </>
                    )}

                    {b.status === 'WAITING' && (
                      <>
                        <Button
                          type="button"
                          className="min-h-[48px]"
                          isLoading={isBusy}
                          onClick={() =>
                            b.source === 'STAFF_WALK_IN'
                              ? void runBookingAction(
                                  b.id,
                                  () => startBooking(b.id, {}),
                                  'Wash started.',
                                )
                              : openStartDialog(b)
                          }
                        >
                          {b.source === 'STAFF_WALK_IN' ? 'Start wash' : 'Start with code'}
                        </Button>
                        <Button
                          type="button"
                          variant="secondary"
                          className="min-h-[48px]"
                          disabled={isBusy}
                          onClick={() => openVehicleDialog(b)}
                        >
                          Correct vehicle
                        </Button>
                        <Button
                          type="button"
                          variant="danger"
                          className="min-h-[48px]"
                          disabled={isBusy}
                          onClick={() => {
                            setReason('');
                            setDialog({ kind: 'cancel', booking: b });
                          }}
                        >
                          Cancel
                        </Button>
                      </>
                    )}

                    {b.status === 'WASHING' && (
                      <Button
                        type="button"
                        className="min-h-[48px] sm:min-w-[140px]"
                        isLoading={isBusy}
                        onClick={() =>
                          void runBookingAction(b.id, () => doneBooking(b.id), 'Marked as Done.')
                        }
                      >
                        Done
                      </Button>
                    )}

                    {b.status === 'DONE' && (
                      <Button
                        type="button"
                        className="min-h-[48px] sm:min-w-[160px]"
                        disabled={isBusy}
                        onClick={() => setDialog({ kind: 'paid', booking: b })}
                      >
                        Mark paid ({formatPaise(b.pricePaise)})
                      </Button>
                    )}
                  </div>
                </Card>
              );
            })}
          </div>
        )}
      </div>

      {/* Reject confirm dialog */}
      <ConfirmDialog
        open={dialog?.kind === 'reject'}
        title="Reject this request?"
        description={
          dialog?.kind === 'reject'
            ? `Reject ${dialog.booking.vehicleNumber}. The customer will see the booking as rejected.`
            : undefined
        }
        confirmLabel="Confirm reject"
        confirmVariant="danger"
        loading={dialog?.kind === 'reject' && busyId === dialog.booking.id}
        onClose={resetDialogState}
        onConfirm={() => {
          if (dialog?.kind !== 'reject') return;
          void runBookingAction(
            dialog.booking.id,
            () => rejectBooking(dialog.booking.id, reason.trim() || undefined),
            'Booking rejected.',
          );
        }}
      >
        <Input
          label="Reason (optional)"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          placeholder="e.g. Bay maintenance"
        />
      </ConfirmDialog>

      {/* Cancel confirm dialog (reason required for staff/owner) */}
      <ConfirmDialog
        open={dialog?.kind === 'cancel'}
        title="Cancel this booking?"
        description={
          dialog?.kind === 'cancel'
            ? `Cancel ${dialog.booking.vehicleNumber}. A short reason is required.`
            : undefined
        }
        confirmLabel="Confirm cancel"
        confirmVariant="danger"
        loading={dialog?.kind === 'cancel' && busyId === dialog.booking.id}
        onClose={resetDialogState}
        onConfirm={() => {
          if (dialog?.kind !== 'cancel') return;
          if (!reason.trim()) {
            setActionError('Please enter a cancellation reason.');
            return;
          }
          void runBookingAction(
            dialog.booking.id,
            () => partnerCancelBooking(dialog.booking.id, reason.trim()),
            'Booking cancelled.',
          );
        }}
      >
        <Input
          label="Reason (required)"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          placeholder="e.g. Customer requested cancellation"
          required
        />
      </ConfirmDialog>

      {/* No-show confirm dialog */}
      <ConfirmDialog
        open={dialog?.kind === 'noShow'}
        title="Mark as no-show?"
        description={
          dialog?.kind === 'noShow'
            ? `Only allowed after the 10-minute grace period past slot start (${formatIstTime(dialog.booking.slotStart)}).`
            : undefined
        }
        confirmLabel="Confirm no-show"
        confirmVariant="danger"
        loading={dialog?.kind === 'noShow' && busyId === dialog.booking.id}
        onClose={resetDialogState}
        onConfirm={() => {
          if (dialog?.kind !== 'noShow') return;
          void runBookingAction(
            dialog.booking.id,
            () => noShowBooking(dialog.booking.id, reason.trim() || undefined),
            'Marked as no-show.',
          );
        }}
      >
        <Input
          label="Note (optional)"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          placeholder="e.g. More than 10 min late"
        />
      </ConfirmDialog>

      {/* Start with code or confirmed bypass */}
      <ConfirmDialog
        open={dialog?.kind === 'start'}
        title={bypassMode ? 'Confirm start without code' : 'Start washing'}
        description={
          dialog?.kind === 'start'
            ? dialog.booking.source === 'STAFF_WALK_IN'
              ? `Start washing ${dialog.booking.vehicleNumber} (no start code needed).`
              : bypassMode
                ? `Starting ${dialog.booking.vehicleNumber} without the customer's 4-digit code will be logged.`
                : `Enter the 4-digit start code shown on the customer's phone for ${dialog.booking.vehicleNumber}.`
            : undefined
        }
        confirmLabel={bypassMode ? 'Confirm start without code' : 'Start wash'}
        confirmVariant={bypassMode ? 'danger' : 'primary'}
        loading={dialog?.kind === 'start' && busyId === dialog.booking.id}
        onClose={resetDialogState}
        onConfirm={() => {
          if (dialog?.kind !== 'start') return;
          const b = dialog.booking;
          if (b.source === 'STAFF_WALK_IN') {
            void runBookingAction(b.id, () => startBooking(b.id, {}), 'Wash started.');
            return;
          }
          if (bypassMode) {
            if (!bypassConfirmed) {
              setActionError('Please confirm that you want to start without a code.');
              return;
            }
            if (!reason.trim()) {
              setActionError('Enter a reason for starting without the code.');
              return;
            }
            void runBookingAction(
              b.id,
              () =>
                startBooking(b.id, {
                  bypassStartCode: true,
                  reason: reason.trim(),
                }),
              'Wash started without start code.',
            );
            return;
          }
          if (!/^[0-9]{4}$/.test(startCode.trim())) {
            setActionError('Enter the 4-digit start code.');
            return;
          }
          void runBookingAction(
            b.id,
            () => startBooking(b.id, { startCode: startCode.trim() }),
            'Wash started.',
          );
        }}
      >
        {dialog?.kind === 'start' && dialog.booking.source !== 'STAFF_WALK_IN' && (
          <div className="space-y-3">
            {!bypassMode ? (
              <>
                <Input
                  label="4-digit start code"
                  inputMode="numeric"
                  maxLength={4}
                  value={startCode}
                  onChange={(e) => setStartCode(e.target.value.replace(/\D/g, ''))}
                  placeholder="1234"
                />
                <button
                  type="button"
                  onClick={() => {
                    setBypassMode(true);
                    setBypassConfirmed(false);
                  }}
                  className="inline-flex min-h-[44px] items-center text-sm font-semibold text-[var(--danger)] underline"
                >
                  Start without code instead
                </button>
              </>
            ) : (
              <>
                <Input
                  label="Reason for bypassing code (required)"
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                  placeholder="e.g. Customer's phone battery died"
                />
                <label className="flex min-h-[44px] cursor-pointer items-center gap-2 text-sm font-medium text-[var(--ink)]">
                  <input
                    type="checkbox"
                    checked={bypassConfirmed}
                    onChange={(e) => setBypassConfirmed(e.target.checked)}
                    className="h-4 w-4 accent-[var(--danger)]"
                  />
                  <span>I confirmed the vehicle owner and want to bypass the code.</span>
                </label>
                <button
                  type="button"
                  onClick={() => setBypassMode(false)}
                  className="inline-flex min-h-[44px] items-center text-sm font-semibold text-[var(--blue)] underline"
                >
                  Use 4-digit code instead
                </button>
              </>
            )}
          </div>
        )}
      </ConfirmDialog>

      {/* Mark paid mode selector */}
      {dialog?.kind === 'paid' && (
        <div
          className="fixed inset-0 z-50 flex items-end justify-center bg-[var(--ink)]/45 sm:items-center sm:p-4"
          role="dialog"
          aria-modal="true"
          aria-label="Mark booking paid"
        >
          <div className="w-full max-w-md rounded-t-[20px] border border-[var(--line)] bg-white p-5 shadow-xl sm:rounded-[20px]">
            <h2 className="font-heading text-lg font-extrabold text-[var(--ink)]">
              Collect payment ({formatPaise(dialog.booking.pricePaise)})
            </h2>
            <p className="mt-1 text-sm text-[var(--mut)]">
              Choose how the customer paid for {dialog.booking.vehicleNumber}.
            </p>
            <div className="mt-4 grid grid-cols-2 gap-2.5">
              {(['CASH', 'UPI', 'CARD', 'OTHER'] as PaidMode[]).map((mode) => (
                <Button
                  key={mode}
                  type="button"
                  variant="secondary"
                  className="min-h-[52px]"
                  isLoading={busyId === dialog.booking.id}
                  onClick={() =>
                    void runBookingAction(
                      dialog.booking.id,
                      () => paidBooking(dialog.booking.id, mode),
                      `Marked paid via ${PAID_MODE_LABELS[mode]}.`,
                    )
                  }
                >
                  {PAID_MODE_LABELS[mode]}
                </Button>
              ))}
            </div>
            <div className="mt-4 flex justify-end">
              <Button type="button" variant="ghost" onClick={resetDialogState}>
                Close
              </Button>
            </div>
          </div>
        </div>
      )}

      {/* Correct vehicle dialog */}
      <ConfirmDialog
        open={dialog?.kind === 'vehicle'}
        title="Correct vehicle type"
        description="Confirm the customer agreed to the updated price before saving."
        confirmLabel="Update vehicle"
        loading={dialog?.kind === 'vehicle' && busyId === dialog.booking.id}
        onClose={resetDialogState}
        onConfirm={() => {
          if (dialog?.kind !== 'vehicle') return;
          if (!vehicleConfirmed) {
            setActionError('Confirm that the customer agreed to the new price.');
            return;
          }
          void runBookingAction(
            dialog.booking.id,
            () =>
              correctBookingVehicle(dialog.booking.id, {
                vehicleType,
                customerConfirmed: true,
                note: reason.trim() || undefined,
              }),
            'Vehicle type updated.',
          );
        }}
      >
        <div className="space-y-3">
          <label className="block space-y-1.5">
            <span className="text-sm font-semibold text-[var(--ink)]">Vehicle type</span>
            <select
              value={vehicleType}
              onChange={(e) => setVehicleType(e.target.value as VehicleType)}
              className="min-h-[44px] w-full rounded-[11px] border border-[var(--line)] bg-white px-3 text-sm text-[var(--ink)]"
            >
              {(['BIKE', 'HATCHBACK', 'SEDAN', 'SUV'] as VehicleType[]).map((v) => (
                <option key={v} value={v}>
                  {VEHICLE_LABELS[v]}
                </option>
              ))}
            </select>
          </label>
          <Input
            label="Note (optional)"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="e.g. Confirmed SUV rate at counter"
          />
          <label className="flex min-h-[44px] cursor-pointer items-center gap-2 text-sm font-medium text-[var(--ink)]">
            <input
              type="checkbox"
              checked={vehicleConfirmed}
              onChange={(e) => setVehicleConfirmed(e.target.checked)}
              className="h-4 w-4 accent-[var(--blue)]"
            />
            <span>Customer agreed to the new price and duration.</span>
          </label>
        </div>
      </ConfirmDialog>

      {/* Add staff walk-in dialog */}
      {dialog?.kind === 'walkIn' && (
        <div
          className="fixed inset-0 z-50 flex items-end justify-center bg-[var(--ink)]/45 sm:items-center sm:p-4"
          role="dialog"
          aria-modal="true"
          aria-label="Add walk-in"
        >
          <form
            onSubmit={handleWalkInSubmit}
            className="w-full max-w-md space-y-4 rounded-t-[20px] border border-[var(--line)] bg-white p-5 shadow-xl sm:rounded-[20px]"
          >
            <h2 className="font-heading text-lg font-extrabold text-[var(--ink)]">Add walk-in</h2>
            {shopDetailQuery.isLoading ? (
              <p className="text-sm text-[var(--mut)]">Loading services...</p>
            ) : shopDetailQuery.isError ? (
              <Alert tone="error">Could not load services. Try again.</Alert>
            ) : (
              <>
                <label className="block space-y-1.5">
                  <span className="text-sm font-semibold text-[var(--ink)]">Service</span>
                  <select
                    value={selectedWalkInService?.id ?? ''}
                    onChange={(e) => {
                      setWalkInServiceId(e.target.value);
                      const next = services.find((s) => s.id === e.target.value);
                      if (next?.prices[0]) setWalkInVehicleType(next.prices[0].vehicleType);
                    }}
                    className="min-h-[44px] w-full rounded-[11px] border border-[var(--line)] bg-white px-3 text-sm text-[var(--ink)]"
                  >
                    {services.map((s) => (
                      <option key={s.id} value={s.id}>
                        {s.name}
                      </option>
                    ))}
                  </select>
                </label>

                {selectedWalkInService && (
                  <label className="block space-y-1.5">
                    <span className="text-sm font-semibold text-[var(--ink)]">Vehicle type</span>
                    <select
                      value={
                        selectedWalkInService.prices.some((p) => p.vehicleType === walkInVehicleType)
                          ? walkInVehicleType
                          : selectedWalkInService.prices[0]?.vehicleType ?? 'HATCHBACK'
                      }
                      onChange={(e) => setWalkInVehicleType(e.target.value as VehicleType)}
                      className="min-h-[44px] w-full rounded-[11px] border border-[var(--line)] bg-white px-3 text-sm text-[var(--ink)]"
                    >
                      {selectedWalkInService.prices.map((p) => (
                        <option key={p.vehicleType} value={p.vehicleType}>
                          {VEHICLE_LABELS[p.vehicleType]} — {formatPaise(p.pricePaise)} ({p.durationMin} min)
                        </option>
                      ))}
                    </select>
                  </label>
                )}

                <Input
                  label="Vehicle number"
                  value={walkInVehicleNumber}
                  onChange={(e) => setWalkInVehicleNumber(e.target.value.toUpperCase())}
                  placeholder="MH12AB1234"
                  required
                />
                <div className="grid gap-3 sm:grid-cols-2">
                  <Input
                    label="Customer name (optional)"
                    value={walkInName}
                    onChange={(e) => setWalkInName(e.target.value)}
                    placeholder="Meera"
                  />
                  <Input
                    label="Phone (optional)"
                    inputMode="numeric"
                    maxLength={10}
                    value={walkInPhone}
                    onChange={(e) => setWalkInPhone(e.target.value.replace(/\D/g, ''))}
                    placeholder="9876543210"
                  />
                </div>
              </>
            )}

            <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
              <Button type="button" variant="secondary" disabled={busyId === 'walk-in'} onClick={resetDialogState}>
                Cancel
              </Button>
              <Button
                type="submit"
                isLoading={busyId === 'walk-in'}
                disabled={services.length === 0}
              >
                Add to waiting
              </Button>
            </div>
          </form>
        </div>
      )}

      {showQr && qrUrl && (
        <QrPrintCard
          shopName={shop.name}
          walkInUrl={qrUrl}
          onClose={() => setShowQr(false)}
        />
      )}
    </AppShell>
  );
}
