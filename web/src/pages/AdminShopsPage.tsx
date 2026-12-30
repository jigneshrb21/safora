import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { Alert, Button, Card, StatusBadge } from '../components/ui';
import { ApiError } from '../lib/apiClient';
import { listAdminShops } from '../lib/adminApi';
import {
  formatIstDateTime,
  openStateMeta,
  SHOP_TYPE_LABELS,
  shopStatusMeta,
} from '../lib/format';
import type { ShopStatus } from '../lib/types';

type FilterValue = 'PENDING' | 'ALL' | 'APPROVED' | 'REJECTED' | 'SUSPENDED';

const FILTERS: { value: FilterValue; label: string }[] = [
  { value: 'PENDING', label: 'Pending' },
  { value: 'ALL', label: 'All' },
  { value: 'APPROVED', label: 'Approved' },
  { value: 'REJECTED', label: 'Rejected' },
  { value: 'SUSPENDED', label: 'Suspended' },
];

export function AdminShopsPage() {
  const [filter, setFilter] = useState<FilterValue>('PENDING');
  const [page, setPage] = useState(0);

  const statusParam: ShopStatus | undefined = filter === 'ALL' ? undefined : filter;

  const shopsQuery = useQuery({
    queryKey: ['admin', 'shops', filter, page],
    queryFn: () => listAdminShops({ status: statusParam, page, size: 20 }),
  });

  const data = shopsQuery.data;

  return (
    <AppShell
      title="Admin shops"
      description="Review pending shop applications, inspect private documents, manage approvals, and record shop fee periods."
    >
      <div className="space-y-4">
        <div
          className="flex flex-wrap gap-2"
          role="tablist"
          aria-label="Filter shops by status"
        >
          {FILTERS.map((f) => {
            const active = filter === f.value;
            return (
              <button
                key={f.value}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => {
                  setFilter(f.value);
                  setPage(0);
                }}
                className={`min-h-[44px] rounded-[11px] border px-4 text-sm font-semibold transition-colors ${
                  active
                    ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                    : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                }`}
              >
                {f.label}
              </button>
            );
          })}
        </div>

        {shopsQuery.isLoading ? (
          <div className="space-y-3" aria-busy="true">
            <Card className="h-24 animate-pulse bg-[var(--sky-soft)]">{null}</Card>
            <Card className="h-24 animate-pulse bg-[var(--sky-soft)]">{null}</Card>
          </div>
        ) : shopsQuery.isError ? (
          <Alert tone="error" title="Could not load shops">
            <div className="space-y-2">
              <p>
                {shopsQuery.error instanceof ApiError
                  ? shopsQuery.error.message
                  : 'Please try again.'}
              </p>
              <Button type="button" variant="secondary" onClick={() => void shopsQuery.refetch()}>
                Try again
              </Button>
            </div>
          </Alert>
        ) : !data || data.items.length === 0 ? (
          <Card className="py-10 text-center text-sm text-[var(--mut)]">
            {filter === 'PENDING'
              ? 'No shops are waiting for review right now.'
              : 'No shops match this filter.'}
          </Card>
        ) : (
          <div className="space-y-3">
            {data.items.map((shop) => {
              const sMeta = shopStatusMeta(shop.status);
              const oMeta = openStateMeta(shop.openState);
              return (
                <Card key={shop.id} className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
                  <div className="min-w-0 space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <h2 className="text-base font-extrabold text-[var(--ink)]">{shop.name}</h2>
                      <StatusBadge tone={sMeta.tone} label={sMeta.label} />
                      <StatusBadge tone={oMeta.tone} label={oMeta.label} />
                      <StatusBadge
                        tone={shop.onlineBookingEnabled ? 'ok' : 'neutral'}
                        label={shop.onlineBookingEnabled ? 'Fee active' : 'Online paused'}
                      />
                    </div>
                    <p className="text-sm text-[var(--mut)]">
                      {shop.city} · {shop.pinCode} · {SHOP_TYPE_LABELS[shop.shopType]} · {shop.phone}
                    </p>
                    <p className="text-xs text-[var(--mut)]">
                      Submitted {formatIstDateTime(shop.createdAt)} IST
                    </p>
                  </div>

                  <Link
                    to={`/admin/shops/${shop.id}`}
                    className="safora-btn-primary inline-flex min-h-[44px] shrink-0 items-center justify-center rounded-[11px] px-4 text-sm font-semibold no-underline"
                  >
                    Review shop
                  </Link>
                </Card>
              );
            })}

            {data.totalPages > 1 && (
              <div className="flex items-center justify-between gap-2 pt-2">
                <Button
                  type="button"
                  variant="secondary"
                  disabled={page === 0 || shopsQuery.isFetching}
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                >
                  Previous
                </Button>
                <span className="text-sm font-medium text-[var(--mut)] tabular-nums">
                  Page {data.page + 1} of {data.totalPages}
                </span>
                <Button
                  type="button"
                  variant="secondary"
                  disabled={page + 1 >= data.totalPages || shopsQuery.isFetching}
                  onClick={() => setPage((p) => p + 1)}
                >
                  Next
                </Button>
              </div>
            )}
          </div>
        )}
      </div>
    </AppShell>
  );
}
