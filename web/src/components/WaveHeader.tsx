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

export function WaveHeader({
  children,
  compact = false,
  showAuthActions = true,
}: {
  children?: React.ReactNode;
  compact?: boolean;
  showAuthActions?: boolean;
}) {
  const { user } = useAuth();

  return (
    <header
      className={`safora-hero-bg relative overflow-hidden px-5 ${compact ? 'pb-24 pt-5' : 'pb-28 pt-5 sm:pb-32'}`}
    >
      <div className="relative z-10 mx-auto max-w-[1040px]">
        <nav aria-label="Main navigation" className="flex flex-wrap items-center justify-between gap-3">
          <Link
            to="/"
            className="font-heading inline-flex min-h-[44px] items-center gap-2 text-2xl font-extrabold text-[var(--blue)] no-underline"
          >
            <span
              aria-hidden="true"
              className="inline-flex h-8 w-8 items-center justify-center rounded-full bg-[var(--blue)] text-sm font-extrabold text-white"
            >
              S
            </span>
            <span>Safora</span>
          </Link>

          {showAuthActions && (
            <div className="flex items-center gap-2">
              {user ? (
                <Link
                  to={user.mustChangePassword ? '/change-password' : roleHomePath(user.role)}
                  className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
                >
                  Open dashboard
                </Link>
              ) : (
                <>
                  <Link
                    to="/login"
                    className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
                  >
                    Sign in
                  </Link>
                  <Link
                    to="/signup"
                    className="safora-btn-primary inline-flex min-h-[44px] items-center rounded-[11px] px-4 text-sm font-semibold no-underline"
                  >
                    Sign up
                  </Link>
                </>
              )}
            </div>
          )}
        </nav>

        {children && <div className={compact ? 'mt-7' : 'mt-12 sm:mt-14'}>{children}</div>}
      </div>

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

      <svg
        className="safora-wave safora-wave-back"
        viewBox="0 0 1200 70"
        preserveAspectRatio="none"
        aria-hidden="true"
      >
        <path d="M0 35Q150 0 300 35T600 35T900 35T1200 35V70H0Z" />
      </svg>
      <svg className="safora-wave" viewBox="0 0 1200 70" preserveAspectRatio="none" aria-hidden="true">
        <path d="M0 40Q150 70 300 40T600 40T900 40T1200 40V70H0Z" />
      </svg>
    </header>
  );
}
