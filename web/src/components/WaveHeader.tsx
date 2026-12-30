import { Link } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { roleHomePath } from '../lib/types';

const BUBBLES = [
  { left: '8%', size: 8, delay: '0s' },
  { left: '22%', size: 12, delay: '0.8s' },
  { left: '36%', size: 16, delay: '1.6s' },
  { left: '51%', size: 10, delay: '2.2s' },
  { left: '66%', size: 14, delay: '1.1s' },
  { left: '79%', size: 9, delay: '2.9s' },
  { left: '91%', size: 15, delay: '0.4s' },
];

const WAVE_PATH_BACK = 'M0 44 C 240 8, 480 80, 720 44 C 960 8, 1200 80, 1440 44 V92 H0 Z';
const WAVE_PATH_FRONT = 'M0 34 C 240 62, 480 6, 720 34 C 960 62, 1200 6, 1440 34 V68 H0 Z';

export function SaforaLogo({ className = '' }: { className?: string }) {
  return (
    <Link
      to="/"
      className={`font-heading inline-flex min-h-[44px] items-center gap-2 text-2xl font-extrabold text-[var(--blue)] no-underline ${className}`}
    >
      <span
        aria-hidden="true"
        className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-[var(--blue)] text-sm font-extrabold text-white"
      >
        S
      </span>
      <span>Safora</span>
    </Link>
  );
}

export function WaveBackdrop() {
  return (
    <>
      <div aria-hidden="true" className="pointer-events-none absolute inset-0 overflow-hidden">
        {BUBBLES.map((b, idx) => (
          <span
            key={idx}
            className="safora-drop"
            style={{
              left: b.left,
              width: `${b.size}px`,
              height: `${b.size}px`,
              animationDelay: b.delay,
            }}
          />
        ))}
      </div>

      <div className="safora-wave-wrap" aria-hidden="true">
        <div className="safora-wave-track safora-wave-track-back">
          <svg className="safora-wave-svg safora-wave-svg-back" viewBox="0 0 1440 92" preserveAspectRatio="none">
            <path d={WAVE_PATH_BACK} />
          </svg>
          <svg className="safora-wave-svg safora-wave-svg-back" viewBox="0 0 1440 92" preserveAspectRatio="none">
            <path d={WAVE_PATH_BACK} />
          </svg>
        </div>
      </div>

      <div className="safora-wave-wrap" aria-hidden="true">
        <div className="safora-wave-track">
          <svg className="safora-wave-svg" viewBox="0 0 1440 68" preserveAspectRatio="none">
            <path d={WAVE_PATH_FRONT} />
          </svg>
          <svg className="safora-wave-svg" viewBox="0 0 1440 68" preserveAspectRatio="none">
            <path d={WAVE_PATH_FRONT} />
          </svg>
        </div>
      </div>
    </>
  );
}

export function NavAuthActions({ className = '' }: { className?: string }) {
  const { user } = useAuth();

  if (user) {
    return (
      <div className={`flex items-center gap-2 ${className}`}>
        <Link
          to={user.mustChangePassword ? '/change-password' : roleHomePath(user.role)}
          className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
        >
          Open dashboard
        </Link>
      </div>
    );
  }

  return (
    <div className={`flex items-center gap-2 ${className}`}>
      <Link
        to="/login"
        className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-white px-3.5 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)] sm:px-4"
      >
        Login
      </Link>
      <Link
        to="/signup"
        className="safora-btn-primary inline-flex min-h-[44px] items-center rounded-[11px] px-3.5 text-sm font-semibold no-underline sm:px-4"
      >
        Signup
      </Link>
    </div>
  );
}

export function WaveHeader({
  children,
  compact = false,
  showAuthActions = true,
  centered = false,
}: {
  children?: React.ReactNode;
  compact?: boolean;
  showAuthActions?: boolean;
  centered?: boolean;
}) {
  return (
    <header
      className={`safora-hero-bg relative overflow-hidden px-5 ${compact ? 'pb-24 pt-5' : 'pb-28 pt-5 sm:pb-32'}`}
    >
      <div className="relative z-10 mx-auto max-w-[1040px]">
        <nav aria-label="Main navigation" className="flex flex-wrap items-center justify-between gap-3">
          <SaforaLogo />
          {showAuthActions && <NavAuthActions />}
        </nav>

        {children && (
          <div className={`${compact ? 'mt-7' : 'mt-12 sm:mt-14'} ${centered ? 'mx-auto max-w-md text-center' : ''}`}>
            {children}
          </div>
        )}
      </div>

      <WaveBackdrop />
    </header>
  );
}
