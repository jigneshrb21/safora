import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { AppShell } from '../components/AppShell';
import { Alert, Button, Card } from '../components/ui';

export function AccountPage() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const [loggingOut, setLoggingOut] = useState(false);
  const [logoutError, setLogoutError] = useState<string | null>(null);

  async function handleLogout() {
    setLogoutError(null);
    setLoggingOut(true);
    try {
      await logout();
      navigate('/', { replace: true });
    } catch {
      setLogoutError('Could not logout. Please try again.');
    } finally {
      setLoggingOut(false);
    }
  }

  return (
    <AppShell title="Account" description="Manage your profile, password, and session.">
      <div className="grid gap-5 md:grid-cols-2">
        <Card animated className="space-y-3">
          <h2 className="text-lg font-bold text-[var(--ink)]">Profile</h2>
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
                <dd className="break-all font-semibold text-[var(--ink)]">{user.email}</dd>
              </div>
            )}
            <div className="flex justify-between gap-3 border-t border-[var(--line)] pt-2">
              <dt className="text-[var(--mut)]">Role</dt>
              <dd className="font-semibold text-[var(--ink)]">{user?.role}</dd>
            </div>
          </dl>
        </Card>

        <Card animated className="space-y-4">
          <h2 className="text-lg font-bold text-[var(--ink)]">Security &amp; session</h2>
          {logoutError && <Alert tone="error">{logoutError}</Alert>}
          <div className="space-y-3">
            <Link
              to="/change-password"
              className="inline-flex min-h-[44px] w-full items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-4 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
            >
              Change password
            </Link>
            <Button
              variant="danger"
              className="w-full"
              isLoading={loggingOut}
              disabled={loggingOut}
              onClick={() => void handleLogout()}
            >
              {loggingOut ? 'Logging out…' : 'Logout'}
            </Button>
          </div>
        </Card>
      </div>
    </AppShell>
  );
}
