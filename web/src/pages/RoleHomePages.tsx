import { Link } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { AppShell } from '../components/AppShell';
import { SiteFooter } from '../components/SiteFooter';
import { WaveHeader } from '../components/WaveHeader';
import { Card } from '../components/ui';

function RoleHomeContent({
  title,
  description,
  nextStepNote,
}: {
  title: string;
  description: string;
  nextStepNote: string;
}) {
  const { user } = useAuth();

  return (
    <AppShell title={title} description={description}>
      <div className="grid gap-5 md:grid-cols-2">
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
      </div>
    </AppShell>
  );
}

export function CustomerHomePage() {
  return (
    <RoleHomeContent
      title="Your Safora account"
      description="You are signed in as a customer. Protected cookie authentication is active."
      nextStepNote="Shop discovery, map view, slot booking, live tokens, and wash history will be added in Step 6.2."
    />
  );
}

export function PartnerHomePage() {
  return (
    <RoleHomeContent
      title="Partner workspace"
      description="You are signed in to the shop partner workspace."
      nextStepNote="Shop setup, service rates, live queue controls, walk-ins, earnings, and staff management will be added in Step 6.3."
    />
  );
}

export function AdminHomePage() {
  return (
    <RoleHomeContent
      title="Admin console"
      description="You are signed in with TOTP two-step verification."
      nextStepNote="Shop review, private document links, approval actions, and fee management will be added in Step 6.4."
    />
  );
}

export function NotFoundPage() {
  return (
    <div className="flex min-h-svh flex-col bg-[var(--bg)]">
      <WaveHeader compact centered>
        <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)]">Page not found</h1>
        <p className="mx-auto mt-2 text-sm text-[var(--mut)]">The page you opened does not exist.</p>
      </WaveHeader>
      <main className="relative z-10 mx-auto -mt-12 w-full max-w-md flex-1 px-5 pb-16">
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
      <SiteFooter />
    </div>
  );
}
