import { Link } from 'react-router-dom';
import { shopStatusMeta } from '../lib/format';
import type { ShopStatus } from '../lib/types';
import { Alert, StatusBadge } from './ui';

export function PartnerStatusBanner({
  status,
  reason,
  showAction = false,
  actionTo = '/partner/onboarding',
  actionLabel = 'Edit and resubmit',
}: {
  status: ShopStatus;
  reason: string | null | undefined;
  showAction?: boolean;
  actionTo?: string;
  actionLabel?: string;
}) {
  const meta = shopStatusMeta(status);

  if (status === 'APPROVED') {
    return (
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-[16px] border border-[var(--ok)]/25 bg-[var(--ok-bg)] px-4 py-3">
        <div className="flex flex-wrap items-center gap-2.5">
          <StatusBadge tone={meta.tone} label={meta.label} />
          <p className="text-sm font-medium text-[var(--ink)]">
            Your shop is live on Safora and ready for bookings.
          </p>
        </div>
      </div>
    );
  }

  if (status === 'PENDING') {
    return (
      <Alert tone="warning" title="Under review">
        <div className="space-y-1.5">
          <p>
            Your shop is currently <strong>Pending review</strong>. New bookings and accepting requests stay paused until an admin approves it.
          </p>
          {showAction && (
            <Link to={actionTo} className="inline-flex min-h-[44px] items-center font-semibold text-[var(--blue)] underline">
              Continue registration / check checklist
            </Link>
          )}
        </div>
      </Alert>
    );
  }

  if (status === 'REJECTED') {
    return (
      <Alert tone="error" title="Shop rejected — changes needed">
        <div className="space-y-2">
          <p>
            {reason
              ? `Reason from admin: ${reason}`
              : 'Your submission was rejected. Please review your details, rates, and required documents, then resubmit.'}
          </p>
          {showAction && (
            <Link
              to={actionTo}
              className="safora-btn-primary inline-flex min-h-[44px] items-center justify-center rounded-[11px] px-4 text-sm font-semibold no-underline"
            >
              {actionLabel}
            </Link>
          )}
        </div>
      </Alert>
    );
  }

  return (
    <Alert tone="error" title="Shop suspended">
      <p>
        {reason
          ? `Reason from admin: ${reason}. `
          : 'Your shop is currently suspended. '}
        New bookings, walk-ins, and accepting pending requests are blocked. Existing accepted bookings can still be finished or cancelled.
      </p>
    </Alert>
  );
}
