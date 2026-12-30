import { useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { roleHomePath, type UserRole } from '../lib/types';
import { Alert, Button, StatusBadge } from './ui';
import { SaforaLogo } from './WaveHeader';

function HomeIcon({ className = 'h-5 w-5' }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className={className} aria-hidden="true">
      <path d="M3 10.5L12 3l9 7.5" />
      <path d="M5 9.5V20a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V9.5" />
    </svg>
  );
}

function LockIcon({ className = 'h-5 w-5' }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className={className} aria-hidden="true">
      <rect x="4" y="11" width="16" height="10" rx="2" />
      <path d="M8 11V7a4 4 0 0 1 8 0v4" />
    </svg>
  );
}

function LogoutIcon({ className = 'h-5 w-5' }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className={className} aria-hidden="true">
      <path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4" />
      <polyline points="16 17 21 12 16 7" />
      <line x1="21" y1="12" x2="9" y2="12" />
    </svg>
  );
}

function homeLabel(role: UserRole): string {
  switch (role) {
    case 'CUSTOMER':
      return 'Home';
    case 'OWNER':
    case 'STAFF':
      return 'Workspace';
    case 'ADMIN':
      return 'Console';
  }
}

function roleBadgeMeta(role: UserRole): { label: string; tone: 'aqua' | 'blue' | 'ok' } {
  switch (role) {
    case 'CUSTOMER':
      return { label: 'Customer', tone: 'aqua' };
    case 'OWNER':
    case 'STAFF':
      return { label: 'Partner', tone: 'blue' };
    case 'ADMIN':
      return { label: 'Admin (2FA verified)', tone: 'ok' };
  }
}

export function AppShell({
  title,
  description,
  children,
}: {
  title: string;
  description?: string;
  children: React.ReactNode;
}) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const [signingOut, setSigningOut] = useState(false);
  const [logoutError, setLogoutError] = useState<string | null>(null);

  const role = user?.role ?? 'CUSTOMER';
  const homePath = roleHomePath(role);
  const badge = roleBadgeMeta(role);

  const navItems = [
    { to: homePath, label: homeLabel(role), Icon: HomeIcon },
    { to: '/change-password', label: 'Password', Icon: LockIcon },
  ];

  async function handleLogout() {
    setLogoutError(null);
    setSigningOut(true);
    try {
      await logout();
      navigate('/', { replace: true });
    } catch {
      setLogoutError('Could not sign out. Please try again.');
    } finally {
      setSigningOut(false);
    }
  }

  return (
    <div className="min-h-svh bg-[var(--bg)] lg:flex">
      {/* Desktop Sidebar */}
      <aside className="hidden lg:flex lg:w-64 lg:shrink-0 lg:flex-col lg:border-r lg:border-[var(--line)] lg:bg-white">
        <div className="flex h-full flex-col justify-between p-5">
          <div className="space-y-6">
            <div className="space-y-2.5">
              <SaforaLogo />
              <div>
                <StatusBadge tone={badge.tone} label={badge.label} />
              </div>
            </div>

            <nav aria-label="Workspace navigation" className="space-y-1.5">
              {navItems.map(({ to, label, Icon }) => {
                const active = pathname === to;
                return (
                  <Link
                    key={to}
                    to={to}
                    aria-current={active ? 'page' : undefined}
                    className={`flex min-h-[44px] items-center gap-3 rounded-[11px] px-3.5 text-sm font-semibold no-underline transition-colors ${
                      active
                        ? 'bg-[var(--sky-soft)] text-[var(--blue)]'
                        : 'text-[var(--ink)] hover:bg-[var(--bg)]'
                    }`}
                  >
                    <Icon className="h-5 w-5 shrink-0" />
                    <span>{label}</span>
                  </Link>
                );
              })}
            </nav>
          </div>

          <div className="space-y-3 border-t border-[var(--line)] pt-4">
            {user && (
              <div className="px-1">
                <p className="truncate text-sm font-semibold text-[var(--ink)]">{user.name}</p>
                <p className="truncate text-xs text-[var(--mut)]">{user.phone}</p>
              </div>
            )}
            <Button
              variant="secondary"
              className="w-full"
              isLoading={signingOut}
              onClick={() => void handleLogout()}
            >
              {!signingOut && <LogoutIcon className="h-4 w-4" />}
              <span>{signingOut ? 'Signing out…' : 'Sign out'}</span>
            </Button>
          </div>
        </div>
      </aside>

      {/* Main Content Area */}
      <div className="flex min-w-0 flex-1 flex-col">
        {/* Compact mobile/tablet top bar */}
        <header className="sticky top-0 z-20 flex min-h-[60px] items-center justify-between gap-3 border-b border-[var(--line)] bg-white/95 px-4 py-2 backdrop-blur-sm lg:hidden">
          <SaforaLogo className="text-xl" />
          <StatusBadge tone={badge.tone} label={badge.label} />
        </header>

        <main className="mx-auto w-full max-w-[980px] flex-1 px-4 pb-28 pt-6 sm:px-6 lg:px-10 lg:pb-12 lg:pt-10">
          <div className="mb-6 space-y-1.5">
            <h1 className="font-heading text-2xl font-extrabold text-[var(--ink)] sm:text-3xl">{title}</h1>
            {description && <p className="max-w-[54ch] text-sm text-[var(--mut)] sm:text-base">{description}</p>}
          </div>

          {logoutError && (
            <div className="mb-5">
              <Alert tone="error">{logoutError}</Alert>
            </div>
          )}

          {children}
        </main>
      </div>

      {/* Mobile/Tablet Bottom Navigation */}
      <nav
        aria-label="Bottom navigation"
        className="fixed inset-x-0 bottom-0 z-30 border-t border-[var(--line)] bg-white/95 pb-[env(safe-area-inset-bottom,0px)] backdrop-blur-sm lg:hidden"
      >
        <div className="mx-auto grid max-w-lg grid-cols-3">
          {navItems.map(({ to, label, Icon }) => {
            const active = pathname === to;
            return (
              <Link
                key={to}
                to={to}
                aria-current={active ? 'page' : undefined}
                className={`flex min-h-[56px] flex-col items-center justify-center gap-0.5 px-2 py-2 text-xs font-semibold no-underline transition-colors ${
                  active ? 'text-[var(--blue)]' : 'text-[var(--mut)] hover:text-[var(--ink)]'
                }`}
              >
                <Icon className="h-5 w-5" />
                <span>{label}</span>
              </Link>
            );
          })}

          <button
            type="button"
            disabled={signingOut}
            onClick={() => void handleLogout()}
            className="flex min-h-[56px] flex-col items-center justify-center gap-0.5 px-2 py-2 text-xs font-semibold text-[var(--mut)] transition-colors hover:text-[var(--ink)] disabled:opacity-60"
          >
            <LogoutIcon className="h-5 w-5" />
            <span>{signingOut ? 'Exiting…' : 'Sign out'}</span>
          </button>
        </div>
      </nav>
    </div>
  );
}
