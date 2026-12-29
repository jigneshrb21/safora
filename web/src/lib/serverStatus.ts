type Listener = () => void;

const WAKE_DELAY_MS = 3500;

let inFlightSlowCount = 0;
let lastWakeError = false;
const listeners = new Set<Listener>();

function emit() {
  for (const listener of listeners) {
    listener();
  }
}

export function isServerWakingUp(): boolean {
  return inFlightSlowCount > 0 || lastWakeError;
}

export function subscribeServerStatus(listener: Listener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function trackRequestWakeUp(): () => void {
  let markedSlow = false;
  const timer = globalThis.setTimeout(() => {
    markedSlow = true;
    inFlightSlowCount += 1;
    emit();
  }, WAKE_DELAY_MS);

  return () => {
    globalThis.clearTimeout(timer);
    if (markedSlow) {
      inFlightSlowCount = Math.max(0, inFlightSlowCount - 1);
      emit();
    }
  };
}

export function markServerWakingError(isWaking: boolean): void {
  if (lastWakeError !== isWaking) {
    lastWakeError = isWaking;
    emit();
  }
}

export function resetServerStatusForTests(): void {
  inFlightSlowCount = 0;
  lastWakeError = false;
  emit();
}
