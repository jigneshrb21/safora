import { useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { AdminShopPinMap } from '../components/AdminShopPinMap';
import { AppShell } from '../components/AppShell';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Alert, Button, Card, Input, StatusBadge } from '../components/ui';
import { ApiError } from '../lib/apiClient';
import {
  createAdminShopFee,
  getAdminDocumentSignedUrl,
  getAdminShopDetail,
  listAdminShopFees,
  submitAdminDecision,
} from '../lib/adminApi';
import {
  directionsUrl,
  DOCUMENT_KIND_LABELS,
  formatBytes,
  formatIstDateTime,
  formatPaise,
  formatTimeHm,
  formatWeekday,
  openStateMeta,
  rupeesInputToPaise,
  SERVICE_TYPE_LABELS,
  SHOP_TYPE_LABELS,
  shopStatusMeta,
  todayIstDate,
  addDaysIsoDate,
  VEHICLE_LABELS,
} from '../lib/format';
import type { ApprovalDecision, DocumentMetadata } from '../lib/types';

function istDateTimeLocalToIsoUtc(value: string): string | null {
  const trimmed = value.trim();
  if (!trimmed) return null;
  const isoWithOffset = trimmed.length === 16 ? `${trimmed}:00+05:30` : `${trimmed}+05:30`;
  const parsed = new Date(isoWithOffset);
  if (Number.isNaN(parsed.getTime())) return null;
  return parsed.toISOString();
}

export function AdminShopDetailPage() {
  const { shopId = '' } = useParams();
  const queryClient = useQueryClient();
  const feeAmountRef = useRef<HTMLInputElement | null>(null);

  const [decisionDialog, setDecisionDialog] = useState<ApprovalDecision | null>(null);
  const [decisionReason, setDecisionReason] = useState('');
  const [decisionBusy, setDecisionBusy] = useState(false);
  const [decisionError, setDecisionError] = useState<string | null>(null);
  const [decisionNotice, setDecisionNotice] = useState<string | null>(null);

  const [openingDocId, setOpeningDocId] = useState<string | null>(null);
  const [docError, setDocError] = useState<string | null>(null);
  const [popupBlockedDoc, setPopupBlockedDoc] = useState<DocumentMetadata | null>(null);

  const today = todayIstDate();
  const [feePage, setFeePage] = useState(0);
  const [feeRupees, setFeeRupees] = useState('0');
  const [feeFrom, setFeeFrom] = useState(`${today}T00:00`);
  const [feeTo, setFeeTo] = useState(`${addDaysIsoDate(today, 30)}T23:59`);
  const [feeReference, setFeeReference] = useState('');
  const [feeNote, setFeeNote] = useState('');
  const [feeBusy, setFeeBusy] = useState(false);
  const [feeError, setFeeError] = useState<string | null>(null);
  const [feeNotice, setFeeNotice] = useState<string | null>(null);

  const detailQuery = useQuery({
    queryKey: ['admin', 'shop', shopId],
    queryFn: () => getAdminShopDetail(shopId),
    enabled: Boolean(shopId),
  });

  const feesQuery = useQuery({
    queryKey: ['admin', 'shop', shopId, 'fees', feePage],
    queryFn: () => listAdminShopFees(shopId, feePage, 10),
    enabled: Boolean(shopId),
  });

  async function refreshAll() {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ['admin', 'shop', shopId] }),
      queryClient.invalidateQueries({ queryKey: ['admin', 'shops'] }),
      queryClient.invalidateQueries({ queryKey: ['admin', 'shop', shopId, 'fees'] }),
    ]);
  }

  function jumpToFeeForm() {
    const section = document.getElementById('shop-fees');
    section?.scrollIntoView?.({ behavior: 'smooth', block: 'start' });
    window.setTimeout(() => feeAmountRef.current?.focus(), 100);
  }

  // Opens a blank tab synchronously to avoid popup blockers; never stores or logs signed URLs.
  async function handleOpenDocument(doc: DocumentMetadata) {
    setDocError(null);
    setPopupBlockedDoc(null);

    const popup = window.open('', '_blank');
    if (!popup) {
      setPopupBlockedDoc(doc);
      setDocError(
        'Your browser blocked the new tab. Tap the button below to try opening the document again.',
      );
      return;
    }

    try {
      popup.opener = null;
    } catch {
      // Some restricted environments may disallow reassigning opener.
    }

    setOpeningDocId(doc.id);
    try {
      const signed = await getAdminDocumentSignedUrl(shopId, doc.id);
      popup.location.assign(signed.url);
    } catch (err) {
      popup.close();
      setDocError(
        err instanceof ApiError
          ? err.message
          : 'Could not open this document. Please try again.',
      );
    } finally {
      setOpeningDocId(null);
    }
  }

  async function handleConfirmDecision() {
    if (!decisionDialog) return;
    const trimmedReason = decisionReason.trim();
    if ((decisionDialog === 'REJECTED' || decisionDialog === 'SUSPENDED') && !trimmedReason) {
      setDecisionError('A reason is required when rejecting or suspending a shop.');
      return;
    }

    setDecisionError(null);
    setDecisionNotice(null);
    setDecisionBusy(true);
    try {
      await submitAdminDecision(shopId, {
        decision: decisionDialog,
        reason: trimmedReason || null,
      });
      const label =
        decisionDialog === 'APPROVED'
          ? 'Shop approved.'
          : decisionDialog === 'REJECTED'
            ? 'Shop rejected.'
            : decisionDialog === 'SUSPENDED'
              ? 'Shop suspended.'
              : 'Shop reinstated.';
      setDecisionNotice(label);
      setDecisionDialog(null);
      setDecisionReason('');
      await refreshAll();
    } catch (err) {
      setDecisionError(
        err instanceof ApiError ? err.message : 'Could not save decision. Please try again.',
      );
    } finally {
      setDecisionBusy(false);
    }
  }

  async function handleCreateFee(e: React.FormEvent) {
    e.preventDefault();
    setFeeError(null);
    setFeeNotice(null);

    const amountPaise = rupeesInputToPaise(feeRupees);
    if (amountPaise === null || amountPaise < 0) {
      setFeeError('Enter a valid amount in rupees (0 or higher).');
      return;
    }
    const validFrom = istDateTimeLocalToIsoUtc(feeFrom);
    const validTo = istDateTimeLocalToIsoUtc(feeTo);
    if (!validFrom || !validTo) {
      setFeeError('Enter valid start and end dates in IST.');
      return;
    }
    if (new Date(validTo).getTime() <= new Date(validFrom).getTime()) {
      setFeeError('End date must be after the start date.');
      return;
    }

    setFeeBusy(true);
    try {
      await createAdminShopFee(shopId, {
        amountPaise,
        validFrom,
        validTo,
        reference: feeReference.trim() || null,
        note: feeNote.trim() || null,
      });
      setFeeReference('');
      setFeeNote('');
      setFeeNotice(
        amountPaise === 0
          ? 'Free testing fee period recorded.'
          : `Fee period of ${formatPaise(amountPaise)} recorded.`,
      );
      setFeePage(0);
      await refreshAll();
    } catch (err) {
      setFeeError(
        err instanceof ApiError ? err.message : 'Could not record fee period. Please try again.',
      );
    } finally {
      setFeeBusy(false);
    }
  }

  if (detailQuery.isLoading) {
    return (
      <AppShell title="Shop review" description="Loading shop details...">
        <Card className="h-40 animate-pulse bg-[var(--sky-soft)]" aria-busy="true">{null}</Card>
      </AppShell>
    );
  }

  if (detailQuery.isError || !detailQuery.data) {
    return (
      <AppShell title="Shop review">
        <Alert tone="error" title="Could not load shop details">
          <div className="space-y-2">
            <p>
              {detailQuery.error instanceof ApiError
                ? detailQuery.error.message
                : 'Please try again.'}
            </p>
            <div className="flex flex-wrap gap-2">
              <Button type="button" variant="secondary" onClick={() => void detailQuery.refetch()}>
                Try again
              </Button>
              <Link
                to="/admin"
                className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline"
              >
                Back to shops
              </Link>
            </div>
          </div>
        </Alert>
      </AppShell>
    );
  }

  const shop = detailQuery.data;
  const sMeta = shopStatusMeta(shop.status);
  const oMeta = openStateMeta(shop.openState);
  const feeData = feesQuery.data;

  const needsReason = decisionDialog === 'REJECTED' || decisionDialog === 'SUSPENDED';

  return (
    <AppShell
      title={shop.name}
      description={`${shop.city} · ${shop.pinCode} · ${SHOP_TYPE_LABELS[shop.shopType]}`}
      actions={
        <Link
          to="/admin"
          className="inline-flex min-h-[44px] items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
        >
          ← All shops
        </Link>
      }
    >
      <div className="space-y-5">
        {decisionError && <Alert tone="error">{decisionError}</Alert>}
        {decisionNotice && <Alert tone="success">{decisionNotice}</Alert>}

        {/* Post-approval warning when no active fee exists */}
        {shop.status === 'APPROVED' && !shop.onlineBookingEnabled && (
          <Alert tone="warning" title="Online booking is still paused">
            <div className="space-y-2">
              <p>
                This shop is approved, but online booking stays paused until a fee period is recorded (use <strong>₹0</strong> for testing free periods). No fee is added automatically.
              </p>
              <Button type="button" variant="secondary" onClick={jumpToFeeForm}>
                Go to fee form
              </Button>
            </div>
          </Alert>
        )}

        {/* Status & Decision Actions */}
        <Card className="space-y-3">
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge tone={sMeta.tone} label={sMeta.label} />
            <StatusBadge tone={oMeta.tone} label={oMeta.label} />
            <StatusBadge
              tone={shop.onlineBookingEnabled ? 'ok' : 'neutral'}
              label={shop.onlineBookingEnabled ? 'Online booking active' : 'Online booking paused'}
            />
          </div>

          <div className="flex flex-wrap gap-2">
            {shop.status === 'PENDING' && (
              <>
                <Button
                  type="button"
                  className="min-h-[48px]"
                  disabled={decisionBusy}
                  onClick={() => {
                    setDecisionError(null);
                    setDecisionReason('');
                    setDecisionDialog('APPROVED');
                  }}
                >
                  Approve shop
                </Button>
                <Button
                  type="button"
                  variant="danger"
                  className="min-h-[48px]"
                  disabled={decisionBusy}
                  onClick={() => {
                    setDecisionError(null);
                    setDecisionReason('');
                    setDecisionDialog('REJECTED');
                  }}
                >
                  Reject shop
                </Button>
              </>
            )}

            {shop.status === 'APPROVED' && (
              <Button
                type="button"
                variant="danger"
                className="min-h-[48px]"
                disabled={decisionBusy}
                onClick={() => {
                  setDecisionError(null);
                  setDecisionReason('');
                  setDecisionDialog('SUSPENDED');
                }}
              >
                Suspend shop
              </Button>
            )}

            {shop.status === 'SUSPENDED' && (
              <Button
                type="button"
                className="min-h-[48px]"
                disabled={decisionBusy}
                onClick={() => {
                  setDecisionError(null);
                  setDecisionReason('');
                  setDecisionDialog('REINSTATED');
                }}
              >
                Reinstate shop
              </Button>
            )}
          </div>
        </Card>

        {/* Owner contact & Shop info */}
        <div className="grid gap-4 md:grid-cols-2">
          <Card className="space-y-3">
            <h2 className="text-base font-bold text-[var(--ink)]">Owner contact</h2>
            {shop.owner ? (
              <dl className="space-y-2 text-sm">
                <div className="flex justify-between gap-2 border-t border-[var(--line)] pt-2">
                  <dt className="text-[var(--mut)]">Name</dt>
                  <dd className="font-semibold text-[var(--ink)]">{shop.owner.name}</dd>
                </div>
                <div className="flex justify-between gap-2 border-t border-[var(--line)] pt-2">
                  <dt className="text-[var(--mut)]">Phone</dt>
                  <dd>
                    <a
                      href={`tel:+91${shop.owner.phone}`}
                      className="font-semibold text-[var(--blue)] underline"
                    >
                      {shop.owner.phone}
                    </a>
                  </dd>
                </div>
                {shop.owner.email && (
                  <div className="flex justify-between gap-2 border-t border-[var(--line)] pt-2">
                    <dt className="text-[var(--mut)]">Email</dt>
                    <dd className="truncate">
                      <a
                        href={`mailto:${shop.owner.email}`}
                        className="font-semibold text-[var(--blue)] underline"
                      >
                        {shop.owner.email}
                      </a>
                    </dd>
                  </div>
                )}
              </dl>
            ) : (
              <p className="text-sm text-[var(--mut)]">Owner account details unavailable.</p>
            )}
          </Card>

          <Card className="space-y-3">
            <h2 className="text-base font-bold text-[var(--ink)]">Shop details</h2>
            <dl className="space-y-2 text-sm">
              <div className="flex justify-between gap-2 border-t border-[var(--line)] pt-2">
                <dt className="text-[var(--mut)]">Shop phone</dt>
                <dd>
                  <a href={`tel:+91${shop.phone}`} className="font-semibold text-[var(--blue)] underline">
                    {shop.phone}
                  </a>
                </dd>
              </div>
              <div className="flex justify-between gap-2 border-t border-[var(--line)] pt-2">
                <dt className="text-[var(--mut)]">Address</dt>
                <dd className="text-right font-semibold text-[var(--ink)]">
                  {shop.address}, {shop.city} - {shop.pinCode}
                </dd>
              </div>
              <div className="flex justify-between gap-2 border-t border-[var(--line)] pt-2">
                <dt className="text-[var(--mut)]">Bays &amp; type</dt>
                <dd className="font-semibold text-[var(--ink)]">
                  {shop.bays} bay{shop.bays === 1 ? '' : 's'} · {SHOP_TYPE_LABELS[shop.shopType]}
                </dd>
              </div>
              {shop.gstin && (
                <div className="flex justify-between gap-2 border-t border-[var(--line)] pt-2">
                  <dt className="text-[var(--mut)]">GSTIN</dt>
                  <dd className="font-semibold text-[var(--ink)]">{shop.gstin}</dd>
                </div>
              )}
            </dl>
          </Card>
        </div>

        {/* Map location */}
        <Card className="space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-base font-bold text-[var(--ink)]">Map location</h2>
              <p className="text-xs text-[var(--mut)] tabular-nums">
                {shop.latitude.toFixed(5)}, {shop.longitude.toFixed(5)}
              </p>
            </div>
            <a
              href={directionsUrl(shop.latitude, shop.longitude)}
              target="_blank"
              rel="noreferrer"
              className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--blue)] no-underline hover:bg-[var(--sky-soft)]"
            >
              Open in Maps
            </a>
          </div>
          <AdminShopPinMap name={shop.name} latitude={shop.latitude} longitude={shop.longitude} />
        </Card>

        {/* Private Documents */}
        <Card className="space-y-3">
          <div>
            <h2 className="text-base font-bold text-[var(--ink)]">Private verification documents</h2>
            <p className="text-xs text-[var(--mut)]">
              Documents open in a new tab with short-lived signed links. Links are never saved or logged.
            </p>
          </div>

          {docError && (
            <Alert tone="error">
              <div className="space-y-2">
                <p>{docError}</p>
                {popupBlockedDoc && (
                  <Button
                    type="button"
                    variant="secondary"
                    onClick={() => void handleOpenDocument(popupBlockedDoc)}
                  >
                    Tap to open {DOCUMENT_KIND_LABELS[popupBlockedDoc.kind].split(' (')[0]}
                  </Button>
                )}
              </div>
            </Alert>
          )}

          {shop.documents.length === 0 ? (
            <p className="text-sm text-[var(--mut)]">No documents uploaded yet.</p>
          ) : (
            <div className="space-y-2">
              {shop.documents.map((doc) => (
                <div
                  key={doc.id}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-[12px] border border-[var(--line)] bg-[var(--bg)] p-3"
                >
                  <div className="text-sm">
                    <p className="font-bold text-[var(--ink)]">
                      {DOCUMENT_KIND_LABELS[doc.kind].split(' (')[0]}
                    </p>
                    <p className="text-xs text-[var(--mut)]">
                      {doc.mimeType}
                      {doc.sizeBytes ? ` · ${formatBytes(doc.sizeBytes)}` : ''} · Uploaded{' '}
                      {formatIstDateTime(doc.createdAt)} IST
                    </p>
                  </div>
                  <Button
                    type="button"
                    variant="secondary"
                    isLoading={openingDocId === doc.id}
                    onClick={() => void handleOpenDocument(doc)}
                  >
                    Open document
                  </Button>
                </div>
              ))}
            </div>
          )}
        </Card>

        {/* Photos */}
        <Card className="space-y-3">
          <h2 className="text-base font-bold text-[var(--ink)]">Shop photos ({shop.photos.length})</h2>
          {shop.photos.length === 0 ? (
            <p className="text-sm text-[var(--mut)]">No photos uploaded yet.</p>
          ) : (
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
              {shop.photos.map((photo) => (
                <div key={photo.id} className="space-y-1.5 rounded-[12px] border border-[var(--line)] bg-[var(--bg)] p-2">
                  <img
                    src={photo.url}
                    alt={`${shop.name} ${photo.kind.toLowerCase()}`}
                    className="h-32 w-full rounded-[8px] object-cover"
                  />
                  <StatusBadge
                    tone={photo.kind === 'FRONT' ? 'blue' : 'neutral'}
                    label={photo.kind === 'FRONT' ? 'Front photo' : 'Gallery'}
                  />
                </div>
              ))}
            </div>
          )}
        </Card>

        {/* Rates & Services */}
        <Card className="space-y-3">
          <h2 className="text-base font-bold text-[var(--ink)]">Services &amp; rates (GST inclusive)</h2>
          {shop.services.length === 0 ? (
            <p className="text-sm text-[var(--mut)]">No active services added yet.</p>
          ) : (
            <div className="space-y-3">
              {shop.services.map((svc) => (
                <div key={svc.id} className="space-y-2 rounded-[12px] border border-[var(--line)] bg-[var(--bg)] p-3">
                  <div className="flex flex-wrap items-center gap-2">
                    <h3 className="text-sm font-bold text-[var(--ink)]">{svc.name}</h3>
                    <StatusBadge tone={svc.type === 'CUSTOM' ? 'aqua' : 'blue'} label={SERVICE_TYPE_LABELS[svc.type]} />
                  </div>
                  <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
                    {svc.prices.map((p) => (
                      <div key={p.id} className="rounded-[10px] border border-[var(--line)] bg-white px-2.5 py-2">
                        <p className="text-xs text-[var(--mut)]">{VEHICLE_LABELS[p.vehicleType]}</p>
                        <p className="text-sm font-bold text-[var(--ink)] tabular-nums">{formatPaise(p.pricePaise)}</p>
                        <p className="text-xs text-[var(--mut)] tabular-nums">{p.durationMin} min</p>
                      </div>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          )}
        </Card>

        {/* Opening hours */}
        <Card className="space-y-3">
          <h2 className="text-base font-bold text-[var(--ink)]">Opening hours (IST)</h2>
          {shop.hours.length === 0 ? (
            <p className="text-sm text-[var(--mut)]">No hours configured.</p>
          ) : (
            <div className="grid gap-2 sm:grid-cols-2">
              {shop.hours.map((h) => (
                <div
                  key={h.weekday}
                  className="flex items-center justify-between rounded-[10px] border border-[var(--line)] bg-[var(--bg)] px-3 py-2 text-sm"
                >
                  <span className="font-semibold text-[var(--ink)]">{formatWeekday(h.weekday)}</span>
                  <span className="text-[var(--mut)]">
                    {h.closed
                      ? 'Closed'
                      : `${formatTimeHm(h.opensAt)} – ${formatTimeHm(h.closesAt)}`}
                  </span>
                </div>
              ))}
            </div>
          )}
        </Card>

        {/* Shop Fees */}
        <Card className="space-y-4">
          <div id="shop-fees" className="scroll-mt-24 flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-lg font-bold text-[var(--ink)]">Shop fees</h2>
              <p className="text-xs text-[var(--mut)]">
                Set amount explicitly per record. Use ₹0 for free testing periods (no global flag).
              </p>
            </div>
            <StatusBadge
              tone={shop.onlineBookingEnabled ? 'ok' : 'warn'}
              label={shop.onlineBookingEnabled ? 'Online active' : 'Online paused'}
            />
          </div>

          {shop.feeValidTo && (
            <p className="text-sm font-medium text-[var(--ink)]">
              Current fee valid until: <strong>{formatIstDateTime(shop.feeValidTo)} IST</strong>
            </p>
          )}

          {feeError && <Alert tone="error">{feeError}</Alert>}
          {feeNotice && <Alert tone="success">{feeNotice}</Alert>}

          <form onSubmit={handleCreateFee} className="space-y-3 rounded-[14px] border border-[var(--line)] bg-[var(--bg)] p-4">
            <h3 className="text-sm font-bold text-[var(--ink)]">Record fee period</h3>
            <div className="grid gap-3 sm:grid-cols-3">
              <Input
                ref={feeAmountRef}
                label="Amount (₹)"
                type="number"
                inputMode="decimal"
                min="0"
                step="1"
                value={feeRupees}
                onChange={(e) => setFeeRupees(e.target.value)}
                required
              />
              <Input
                label="Valid from (IST)"
                type="datetime-local"
                value={feeFrom}
                onChange={(e) => setFeeFrom(e.target.value)}
                required
              />
              <Input
                label="Valid to (IST)"
                type="datetime-local"
                value={feeTo}
                onChange={(e) => setFeeTo(e.target.value)}
                required
              />
            </div>
            <div className="grid gap-3 sm:grid-cols-2">
              <Input
                label="Reference (optional)"
                value={feeReference}
                onChange={(e) => setFeeReference(e.target.value)}
                placeholder="e.g. TEST-FREE-001"
              />
              <Input
                label="Note (optional)"
                value={feeNote}
                onChange={(e) => setFeeNote(e.target.value)}
                placeholder="e.g. Pilot testing free period"
              />
            </div>
            <div className="flex justify-end">
              <Button type="submit" isLoading={feeBusy} className="min-h-[48px]">
                Record fee period
              </Button>
            </div>
          </form>

          <div className="space-y-2">
            <h3 className="text-sm font-bold text-[var(--ink)]">Fee history</h3>
            {feesQuery.isLoading ? (
              <p className="text-sm text-[var(--mut)]">Loading fees...</p>
            ) : feesQuery.isError ? (
              <Alert tone="error">Could not load fee history.</Alert>
            ) : !feeData || feeData.items.length === 0 ? (
              <p className="text-sm text-[var(--mut)]">No fee periods recorded yet.</p>
            ) : (
              <>
                {feeData.items.map((item) => (
                  <div
                    key={item.id}
                    className="rounded-[12px] border border-[var(--line)] bg-white p-3 text-sm"
                  >
                    <p className="font-bold text-[var(--ink)] tabular-nums">
                      {item.amountPaise === 0
                        ? '₹0 (Free testing period)'
                        : formatPaise(item.amountPaise)}
                    </p>
                    <p className="text-xs text-[var(--mut)]">
                      {formatIstDateTime(item.validFrom)} → {formatIstDateTime(item.validTo)} IST
                    </p>
                    {(item.reference || item.note) && (
                      <p className="text-xs text-[var(--mut)]">
                        {[item.reference, item.note].filter(Boolean).join(' · ')}
                      </p>
                    )}
                  </div>
                ))}

                {feeData.totalPages > 1 && (
                  <div className="flex items-center justify-between pt-2">
                    <Button
                      type="button"
                      variant="secondary"
                      disabled={feePage === 0}
                      onClick={() => setFeePage((p) => Math.max(0, p - 1))}
                    >
                      Previous
                    </Button>
                    <span className="text-xs text-[var(--mut)] tabular-nums">
                      Page {feeData.page + 1} of {feeData.totalPages}
                    </span>
                    <Button
                      type="button"
                      variant="secondary"
                      disabled={feePage + 1 >= feeData.totalPages}
                      onClick={() => setFeePage((p) => p + 1)}
                    >
                      Next
                    </Button>
                  </div>
                )}
              </>
            )}
          </div>
        </Card>

        {/* Approval History */}
        <Card className="space-y-3">
          <h2 className="text-base font-bold text-[var(--ink)]">Approval history</h2>
          {shop.approvals.length === 0 ? (
            <p className="text-sm text-[var(--mut)]">No admin decisions recorded yet.</p>
          ) : (
            <div className="space-y-2">
              {shop.approvals.map((a) => (
                <div
                  key={a.id}
                  className="rounded-[12px] border border-[var(--line)] bg-[var(--bg)] p-3 text-sm"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <StatusBadge
                      tone={
                        a.decision === 'APPROVED' || a.decision === 'REINSTATED'
                          ? 'ok'
                          : 'danger'
                      }
                      label={a.decision}
                    />
                    <span className="text-xs text-[var(--mut)]">
                      {formatIstDateTime(a.createdAt)} IST
                    </span>
                  </div>
                  {a.reason && <p className="mt-1.5 text-xs text-[var(--ink)]">{a.reason}</p>}
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>

      {/* Decision Confirm Dialog */}
      <ConfirmDialog
        open={decisionDialog !== null}
        title={
          decisionDialog === 'APPROVED'
            ? `Approve ${shop.name}?`
            : decisionDialog === 'REJECTED'
              ? `Reject ${shop.name}?`
              : decisionDialog === 'SUSPENDED'
                ? `Suspend ${shop.name}?`
                : `Reinstate ${shop.name}?`
        }
        description={
          decisionDialog === 'APPROVED'
            ? `Before approving ${shop.name}, make sure you have checked the photos, address proof, map pin, and rates.`
            : decisionDialog === 'REJECTED'
              ? `Provide a clear reason so the owner of ${shop.name} knows what to fix before resubmitting.`
              : decisionDialog === 'SUSPENDED'
                ? `Suspending ${shop.name} blocks new bookings and accepting pending requests immediately.`
                : `Reinstating ${shop.name} makes the shop visible again on Safora.`
        }
        confirmLabel={
          decisionDialog === 'APPROVED'
            ? 'Confirm approve'
            : decisionDialog === 'REJECTED'
              ? 'Confirm reject'
              : decisionDialog === 'SUSPENDED'
                ? 'Confirm suspend'
                : 'Confirm reinstate'
        }
        confirmVariant={needsReason ? 'danger' : 'primary'}
        loading={decisionBusy}
        onClose={() => {
          setDecisionDialog(null);
          setDecisionReason('');
        }}
        onConfirm={() => void handleConfirmDecision()}
      >
        <Input
          label={needsReason ? 'Reason (required)' : 'Note (optional)'}
          value={decisionReason}
          onChange={(e) => setDecisionReason(e.target.value)}
          placeholder={
            needsReason
              ? 'Explain clearly why this action is taken'
              : 'Optional note for audit history'
          }
          required={needsReason}
        />
      </ConfirmDialog>
    </AppShell>
  );
}
