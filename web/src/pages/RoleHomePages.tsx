import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { WaveHeader } from '../components/WaveHeader';
import { Alert, Button, Card, StatusBadge } from '../components/ui';

function RoleShell({
  badge,
  badgeTone,
  title,
  description,
  nextStepNote,
}: {
  badge: string;
  badgeTone: 'blue' | 'aqua' | 'ok';
  title: string;
  description: string;
  nextStepNote: string;
}) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const [signingOut, setSigningOut] = useState(false);
  const [logoutError, setLogoutError] = useState<string | null>(null);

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
    <div className="min-h-svh bg-[var(--bg)]">
      <WaveHeader compact showAuthActions={false}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="space-y-2.5">
            <StatusBadge tone={badgeTone} label={badge} />
            <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)] sm:text-4xl">{title}</h1>
            <p className="max-w-[48ch] text-sm text-[var(--mut)] sm:text-base">{description}</p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Link
              to="/change-password"
              className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
            >
              Change password
            </Link>
            <Button variant="secondary" isLoading={signingOut} onClick={() => void handleLogout()}>
              {signingOut ? 'Signing out…' : 'Sign out'}
            </Button>
          </div>
        </div>
      </WaveHeader>

      <main className="relative z-10 mx-auto -mt-12 grid max-w-[1040px] gap-5 px-5 pb-16 md:grid-cols-2">
        {logoutError && (
          <div className="md:col-span-2">
            <Alert tone="error">{logoutError}</Alert>
          </div>
        )}
        <Card animated className="space-y-3">
          <h2 className="text-lg font-bold text-[var(--ink)]">Account summary</h2>
          <dl className="space-y-2 text-sm">
            <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2">
              <dt className="text-[var(--mut)]">Name</dt>
              <dd className="font-semibold text-[var(--ink)]">{user?.name}</dd>
            </div>
            <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2">
              <dt className="text-[var(--mut)]">Phone</dt>
              <dd className="font-semibold text-[var(--ink)]">{user?.phone}</dd>
            </div>
            {user?.email && (
              <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2">
                <dt className="text-[var(--mut)]">Email</dt>
                <dd className="font-semibold text-[var(--ink)]">{user.email}</dd>
              </div>
            )}
            <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2">
              <dt className="text-[var(--mut)]">Role</dt>
              <dd className="font-semibold text-[var(--ink)]">{user?.role}</dd>
            </div>
          </dl>
        </Card>

        <Card animated className="space-y-2.5">
          <h2 className="text-lg font-bold text-[var(--ink)]">Coming next</h2>
          <p className="text-sm text-[var(--mut)]">{nextStepNote}</p>
        </Card>
      </main>
    </div>
  );
}

export function CustomerHomePage() {
  return (
    <RoleShell
      badge="Customer"
      badgeTone="aqua"
      title="Your Safora account"
      description="You are signed in as a customer. Protected cookie authentication is active."
      nextStepNote="Shop discovery, map view, slot booking, live tokens, and wash history will be added in Step 6.2."
    />
  );
}

export function PartnerHomePage() {
  return (
    <RoleShell
      badge="Partner"
      badgeTone="blue"
      title="Partner workspace"
      description="You are signed in to the shop partner workspace."
      nextStepNote="Shop setup, service rates, live queue controls, walk-ins, earnings, and staff management will be added in Step 6.3."
    />
  );
}

export function AdminHomePage() {
  return (
    <RoleShell
      badge="Admin (2FA verified)"
      badgeTone="ok"
      title="Admin console"
      description="You are signed in with TOTP two-step verification."
      nextStepNote="Shop review, private document links, approval actions, and fee management will be added in Step 6.4."
    />
  );
}

export function NotFoundPage() {
  return (
    <div className="min-h-svh bg-[var(--bg)]">
      <WaveHeader compact>
        <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)]">Page not found</h1>
        <p className="mt-2 text-sm text-[var(--mut)]">The page you opened does not exist.</p>
      </WaveHeader>
      <main className="relative z-10 mx-auto -mt-12 max-w-md px-5 pb-16">
        <Card className="space-y-4 text-center">
          <p className="text-sm text-[var(--mut)]">Go back to the Safora home page to continue.</p>
          <Link
            to="/"
            className="safora-btn-primary inline-flex min-h-[44px] w-full items-center justify-center rounded-[11px] px-4 text-sm font-semibold no-underline"
          >
            Back to home
          </Link>
        </Card>
      </main>
    </div>
  );
}
