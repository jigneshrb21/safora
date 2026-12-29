import { useSyncExternalStore } from 'react';
import { isServerWakingUp, subscribeServerStatus } from '../lib/serverStatus';

export function WakingUpBanner() {
  const waking = useSyncExternalStore(subscribeServerStatus, isServerWakingUp, () => false);

  if (!waking) {
    return null;
  }

  return (
    <div
      role="status"
      aria-live="polite"
      className="border-b border-[var(--warn-line)] bg-[var(--warn-bg)] px-5 py-2.5 text-center text-sm text-[var(--warn)]"
    >
      <span className="font-semibold">Server is waking up:</span>{' '}
      Our test server sleeps when idle and can take up to a minute to respond. Please hang tight.
      <div className="mx-auto mt-2 h-1.5 max-w-xs overflow-hidden rounded-full bg-[#fce7b2]">
        <div className="safora-water-bar h-full w-2/3 rounded-full" />
      </div>
    </div>
  );
}
