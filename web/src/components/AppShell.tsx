import { Link, useLocation } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { roleHomePath, type UserRole } from '../lib/types';
import { StatusBadge } from './ui';
import { SaforaLogo } from './WaveHeader';

function ShopsIcon({ className = 'h-5 w-5' }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className={className} aria-hidden="true">
      <path d="M3 10.5L12 3l9 7.5" />
      <path d="M5 9.5V20a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V9.5" />
    </svg>
  );
}

function CalendarIcon({ className = 'h-5 w-5' }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className={className} aria-hidden="true">
      <rect x="3" y="4" width="18" height="18" rx="2" />
      <line x1="16" y1="2" x2="16" y2="6" />
      <line x1="8" y1="2" x2="8" y2="6" />
      <line x1="3" y1="10" x2="21" y2="10" />
    </svg>
  );
}

function CarIcon({ className = 'h-5 w-5' }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className={className} aria-hidden="true">
      <path d="M5 17H3v-5l2-5h14l2 5v5h-2" />
      <circle cx="7.5" cy="17.5" r="2.5" />
      <circle cx="16.5" cy="17.5" r="2.5" />
      <path d="M10 17h4" />
    </svg>
  );
}

function UserIcon({ className = 'h-5 w-5' }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className={className} aria-hidden="true">
      <circle cx="12" cy="8" r="4" />
      <path d="M4 20c1.8-4 14.2-4 16 0" />
    </svg>
  );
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

interface NavItem {
  to: string;
  label: string;
  Icon: typeof ShopsIcon;
  matches: (pathname: string) => boolean;
}

function navItemsForRole(role: UserRole): NavItem[] {
  if (role === 'CUSTOMER') {
    return [
      {
        to: '/app',
        label: 'Shops',
        Icon: ShopsIcon,
        matches: (p) => p === '/app' || p.startsWith('/app/shops'),
      },
      {
        to: '/app/bookings',
        label: 'Bookings',
        Icon: CalendarIcon,
        matches: (p) => p.startsWith('/app/bookings'),
      },
      {
        to: '/app/vehicles',
        label: 'Vehicles',
        Icon: CarIcon,
        matches: (p) => p.startsWith('/app/vehicles'),
      },
      {
        to: '/account',
        label: 'Account',
        Icon: UserIcon,
        matches: (p) => p === '/account' || p === '/change-password',
      },
    ];
  }

  if (role === 'OWNER') {
    return [
      {
        to: '/partner',
        label: 'Queue',
        Icon: CalendarIcon,
        matches: (p) => p === '/partner' || p.startsWith('/partner/onboarding'),
      },
      {
        to: '/partner/shop',
        label: 'Shop',
        Icon: ShopsIcon,
        matches: (p) => p === '/partner/shop',
      },
      {
        to: '/partner/staff',
        label: 'Staff',
        Icon: UserIcon,
        matches: (p) => p === '/partner/staff',
      },
      {
        to: '/partner/earnings',
        label: 'Earnings',
        Icon: CarIcon,
        matches: (p) => p === '/partner/earnings',
      },
      {
        to: '/account',
        label: 'Account',
        Icon: UserIcon,
        matches: (p) => p === '/account' || p === '/change-password',
      },
    ];
  }

  if (role === 'STAFF') {
    return [
      {
        to: '/partner',
        label: 'Queue',
        Icon: CalendarIcon,
        matches: (p) => p === '/partner',
      },
      {
        to: '/account',
        label: 'Account',
        Icon: UserIcon,
        matches: (p) => p === '/account' || p === '/change-password',
      },
    ];
  }

  const homePath = roleHomePath(role);
  return [
    {
      to: homePath,
      label: 'Shops',
      Icon: ShopsIcon,
      matches: (p) => p === homePath || p.startsWith('/admin/shops'),
    },
    {
      to: '/account',
      label: 'Account',
      Icon: UserIcon,
      matches: (p) => p === '/account' || p === '/change-password',
    },
  ];
}

export function AppShell({
  title,
  description,
  actions,
  children,
}: {
  title: string;
  description?: string;
  actions?: React.ReactNode;
  children: React.ReactNode;
}) {
  const { user } = useAuth();
  const { pathname } = useLocation();
  const role = user?.role ?? 'CUSTOMER';
  const badge = roleBadgeMeta(role);
  const navItems = navItemsForRole(role);

  return (
    <div className="min-h-svh bg-[var(--bg)] lg:flex">
      {/* Desktop Sidebar */}
      <aside className="hidden lg:flex lg:w-64 lg:shrink-0 lg:flex-col lg:border-r lg:border-[var(--line)] lg:bg-white">
        <div className="sticky top-0 flex h-svh flex-col justify-between p-5">
          <div className="space-y-6">
            <div className="space-y-2.5">
              <SaforaLogo />
              <div>
                <StatusBadge tone={badge.tone} label={badge.label} />
              </div>
            </div>

            <nav aria-label="Workspace navigation" className="space-y-1.5">
              {navItems.map(({ to, label, Icon, matches }) => {
                const active = matches(pathname);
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

          {user && (
            <div className="border-t border-[var(--line)] pt-4">
              <Link
                to="/account"
                className="flex min-h-[44px] items-center gap-3 rounded-[11px] px-2 py-1.5 no-underline hover:bg-[var(--bg)]"
              >
                <span
                  aria-hidden="true"
                  className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-[var(--sky-soft)] text-sm font-bold text-[var(--blue)]"
                >
                  {user.name.slice(0, 1).toUpperCase()}
                </span>
                <span className="min-w-0">
                  <span className="block truncate text-sm font-semibold text-[var(--ink)]">{user.name}</span>
                  <span className="block truncate text-xs text-[var(--mut)]">{user.phone}</span>
                </span>
              </Link>
            </div>
          )}
        </div>
      </aside>

      {/* Main Content Area */}
      <div className="flex min-w-0 flex-1 flex-col">
        {/* Compact mobile/tablet top bar */}
        <header className="sticky top-0 z-20 flex min-h-[60px] items-center justify-between gap-3 border-b border-[var(--line)] bg-white/95 px-4 py-2 backdrop-blur-sm lg:hidden">
          <SaforaLogo className="text-xl" />
          <StatusBadge tone={badge.tone} label={badge.label} />
        </header>

        <main className="mx-auto w-full max-w-[1040px] flex-1 px-4 pb-28 pt-5 sm:px-6 lg:px-10 lg:pb-12 lg:pt-8">
          <div className="mb-6 flex flex-wrap items-end justify-between gap-3">
            <div className="space-y-1">
              <h1 className="font-heading text-2xl font-extrabold text-[var(--ink)] sm:text-3xl">{title}</h1>
              {description && <p className="max-w-[54ch] text-sm text-[var(--mut)] sm:text-base">{description}</p>}
            </div>
            {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
          </div>

          {children}
        </main>
      </div>

      {/* Mobile/Tablet Bottom Navigation: Shops, Bookings, Vehicles, Account (4 items for customers) */}
      <nav
        aria-label="Bottom navigation"
        className="fixed inset-x-0 bottom-0 z-30 border-t border-[var(--line)] bg-white/95 pb-[env(safe-area-inset-bottom,0px)] backdrop-blur-sm lg:hidden"
      >
        <div
          className={`mx-auto grid max-w-lg ${
            navItems.length === 5
              ? 'grid-cols-5'
              : navItems.length === 4
                ? 'grid-cols-4'
                : 'grid-cols-2'
          }`}
        >
          {navItems.map(({ to, label, Icon, matches }) => {
            const active = matches(pathname);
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
        </div>
      </nav>
    </div>
  );
}
