import { formatWeekday } from '../lib/format';
import type { ShopHourInput } from '../lib/types';

export function ShopHoursEditor({
  hours,
  onChange,
  disabled = false,
}: {
  hours: ShopHourInput[];
  onChange: (next: ShopHourInput[]) => void;
  disabled?: boolean;
}) {
  function updateDay(weekday: number, patch: Partial<ShopHourInput>) {
    onChange(
      hours.map((h) => (h.weekday === weekday ? { ...h, ...patch } : h)),
    );
  }

  return (
    <div className="space-y-2.5">
      {hours.map((h) => (
        <div
          key={h.weekday}
          className="grid grid-cols-1 gap-2 rounded-[14px] border border-[var(--line)] bg-white p-3 sm:grid-cols-[88px_1fr_auto] sm:items-center sm:gap-3"
        >
          <span className="text-sm font-bold text-[var(--ink)]">{formatWeekday(h.weekday)}</span>

          {h.closed ? (
            <span className="text-sm font-medium text-[var(--mut)]">Closed</span>
          ) : (
            <div className="grid grid-cols-2 gap-2">
              <label className="block space-y-0.5 text-xs font-medium text-[var(--mut)]">
                <span>Opens</span>
                <input
                  type="time"
                  aria-label={`${formatWeekday(h.weekday)} opens`}
                  value={h.opensAt ?? '09:00'}
                  disabled={disabled}
                  onChange={(e) => updateDay(h.weekday, { opensAt: e.target.value })}
                  className="safora-input min-h-[44px] w-full rounded-[10px] border border-[var(--line)] px-2.5 text-sm text-[var(--ink)]"
                />
              </label>
              <label className="block space-y-0.5 text-xs font-medium text-[var(--mut)]">
                <span>Closes</span>
                <input
                  type="time"
                  aria-label={`${formatWeekday(h.weekday)} closes`}
                  value={h.closesAt ?? '20:00'}
                  disabled={disabled}
                  onChange={(e) => updateDay(h.weekday, { closesAt: e.target.value })}
                  className="safora-input min-h-[44px] w-full rounded-[10px] border border-[var(--line)] px-2.5 text-sm text-[var(--ink)]"
                />
              </label>
            </div>
          )}

          <label className="flex min-h-[44px] cursor-pointer items-center gap-2 text-sm font-medium text-[var(--ink)] sm:justify-end">
            <input
              type="checkbox"
              checked={h.closed}
              disabled={disabled}
              onChange={(e) =>
                updateDay(h.weekday, {
                  closed: e.target.checked,
                  opensAt: e.target.checked ? null : h.opensAt ?? '09:00',
                  closesAt: e.target.checked ? null : h.closesAt ?? '20:00',
                })
              }
              className="h-4 w-4 accent-[var(--blue)]"
            />
            <span>Closed</span>
          </label>
        </div>
      ))}
    </div>
  );
}
