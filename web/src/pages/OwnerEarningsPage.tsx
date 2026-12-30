import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { Alert, Button, Card, Input, StatusBadge } from '../components/ui';
import { ApiError } from '../lib/apiClient';
import {
  addDaysIsoDate,
  formatIstDateTime,
  formatPaise,
  PAID_MODE_LABELS,
  todayIstDate,
} from '../lib/format';
import { getShopEarnings, getShopFees, listMyShops } from '../lib/partnerApi';
import type { PaidMode } from '../lib/types';

export function OwnerEarningsPage() {
  const today = todayIstDate();
  const [from, setFrom] = useState(today);
  const [to, setTo] = useState(today);

  const mineQuery = useQuery({
    queryKey: ['partner', 'shops', 'mine'],
    queryFn: listMyShops,
  });
  const shopId = mineQuery.data?.items[0]?.id ?? null;

  const earningsQuery = useQuery({
    queryKey: ['partner', 'shop', shopId, 'earnings', from, to],
    queryFn: () => getShopEarnings(shopId!, from, to),
    enabled: Boolean(shopId && from && to && from <= to),
  });

  const feesQuery = useQuery({
    queryKey: ['partner', 'shop', shopId, 'fees'],
    queryFn: () => getShopFees(shopId!),
    enabled: Boolean(shopId),
  });

  if (mineQuery.isLoading) {
    return (
      <AppShell title="Earnings & fees" description="Loading shop summary...">
        <Card className="h-28 animate-pulse bg-[var(--sky-soft)]" aria-busy="true">{null}</Card>
      </AppShell>
    );
  }

  if (!shopId) {
    return (
      <AppShell title="Earnings & fees">
        <Card className="space-y-3 text-center">
          <p className="text-sm text-[var(--mut)]">Register your shop first to track earnings and fees.</p>
          <Link
            to="/partner/onboarding"
            className="safora-btn-primary inline-flex min-h-[48px] items-center justify-center rounded-[11px] px-5 text-sm font-semibold no-underline"
          >
            Register your shop
          </Link>
        </Card>
      </AppShell>
    );
  }

  const earnings = earningsQuery.data;
  const fees = feesQuery.data;
  const rangeInvalid = from > to;

  return (
    <AppShell
      title="Earnings & fees"
      description="Paid washes collected directly at your shop (GST inclusive) and your online-booking fee status."
    >
      <div className="space-y-5">
        {/* Date range selector */}
        <Card className="space-y-3">
          <div className="flex flex-wrap gap-2">
            <Button
              type="button"
              variant="secondary"
              onClick={() => {
                setFrom(today);
                setTo(today);
              }}
            >
              Today
            </Button>
            <Button
              type="button"
              variant="secondary"
              onClick={() => {
                setFrom(addDaysIsoDate(today, -6));
                setTo(today);
              }}
            >
              Last 7 days
            </Button>
            <Button
              type="button"
              variant="secondary"
              onClick={() => {
                setFrom(addDaysIsoDate(today, -29));
                setTo(today);
              }}
            >
              Last 30 days
            </Button>
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            <Input
              label="From (IST)"
              type="date"
              value={from}
              onChange={(e) => setFrom(e.target.value)}
            />
            <Input
              label="To (IST)"
              type="date"
              value={to}
              onChange={(e) => setTo(e.target.value)}
            />
          </div>
          {rangeInvalid && (
            <Alert tone="error">The start date must be on or before the end date.</Alert>
          )}
        </Card>

        {/* Earnings summary */}
        {earningsQuery.isLoading ? (
          <Card className="h-28 animate-pulse bg-[var(--sky-soft)]" aria-busy="true">{null}</Card>
        ) : earningsQuery.isError ? (
          <Alert tone="error" title="Could not load earnings">
            <div className="space-y-2">
              <p>{earningsQuery.error instanceof ApiError ? earningsQuery.error.message : 'Please try again.'}</p>
              <Button type="button" variant="secondary" onClick={() => void earningsQuery.refetch()}>
                Try again
              </Button>
            </div>
          </Alert>
        ) : earnings ? (
          <div className="space-y-3">
            <div className="grid gap-3 sm:grid-cols-2">
              <Card>
                <p className="text-xs font-semibold uppercase tracking-wide text-[var(--mut)]">Total collected</p>
                <p className="mt-1 font-heading text-3xl font-extrabold text-[var(--ink)] tabular-nums">
                  {formatPaise(earnings.totalPaise)}
                </p>
                <p className="mt-1 text-xs text-[var(--mut)]">GST inclusive · paid directly to shop</p>
              </Card>
              <Card>
                <p className="text-xs font-semibold uppercase tracking-wide text-[var(--mut)]">Paid washes</p>
                <p className="mt-1 font-heading text-3xl font-extrabold text-[var(--ink)] tabular-nums">
                  {earnings.totalBookings}
                </p>
                <p className="mt-1 text-xs text-[var(--mut)]">
                  {earnings.from} to {earnings.to}
                </p>
              </Card>
            </div>

            <Card className="space-y-3">
              <h2 className="text-base font-bold text-[var(--ink)]">By payment mode</h2>
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                {(['CASH', 'UPI', 'CARD', 'OTHER'] as PaidMode[]).map((mode) => (
                  <div key={mode} className="rounded-[12px] border border-[var(--line)] bg-[var(--bg)] p-3">
                    <p className="text-xs font-medium text-[var(--mut)]">{PAID_MODE_LABELS[mode]}</p>
                    <p className="mt-0.5 text-lg font-extrabold text-[var(--ink)] tabular-nums">
                      {formatPaise(earnings.byPaymentMode[mode] ?? 0)}
                    </p>
                  </div>
                ))}
              </div>
            </Card>
          </div>
        ) : null}

        {/* Fee status & history */}
        <Card className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-lg font-bold text-[var(--ink)]">Online-booking fee status</h2>
              <p className="text-xs text-[var(--mut)]">
                Walk-ins (QR and staff) stay active even when a fee period expires.
              </p>
            </div>
            {fees && (
              <StatusBadge
                tone={fees.onlineBookingEnabled ? 'ok' : 'warn'}
                label={fees.onlineBookingEnabled ? 'Online booking active' : 'Online booking paused'}
              />
            )}
          </div>

          {feesQuery.isLoading ? (
            <p className="text-sm text-[var(--mut)]">Loading fee history...</p>
          ) : feesQuery.isError ? (
            <Alert tone="error">Could not load fee status.</Alert>
          ) : fees ? (
            <>
              {fees.currentValidTo && (
                <p className="text-sm font-medium text-[var(--ink)]">
                  Active until: <strong>{formatIstDateTime(fees.currentValidTo)} IST</strong>
                </p>
              )}

              {fees.items.length === 0 ? (
                <p className="text-sm text-[var(--mut)]">
                  No fee periods recorded yet. Safora admins record each fee period (including free testing periods).
                </p>
              ) : (
                <div className="space-y-2">
                  {fees.items.map((item) => (
                    <div
                      key={item.id}
                      className="flex flex-wrap items-center justify-between gap-2 rounded-[12px] border border-[var(--line)] bg-[var(--bg)] p-3 text-sm"
                    >
                      <div className="space-y-0.5">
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
                    </div>
                  ))}
                </div>
              )}
            </>
          ) : null}
        </Card>
      </div>
    </AppShell>
  );
}
