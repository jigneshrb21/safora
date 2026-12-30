import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { AppShell } from '../components/AppShell';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Alert, Button, Card, Input, PasswordInput, StatusBadge } from '../components/ui';
import { ApiError } from '../lib/apiClient';
import { addStaff, listMyShops, listStaff, updateStaff } from '../lib/partnerApi';
import type { StaffMember } from '../lib/types';

export function OwnerStaffPage() {
  const queryClient = useQueryClient();

  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [tempPassword, setTempPassword] = useState('');
  const [adding, setAdding] = useState(false);

  const [busyUserId, setBusyUserId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [resetTarget, setResetTarget] = useState<StaffMember | null>(null);
  const [resetPassword, setResetPassword] = useState('');
  const [deactivateTarget, setDeactivateTarget] = useState<StaffMember | null>(null);

  const mineQuery = useQuery({
    queryKey: ['partner', 'shops', 'mine'],
    queryFn: listMyShops,
  });
  const shopId = mineQuery.data?.items[0]?.id ?? null;

  const staffQuery = useQuery({
    queryKey: ['partner', 'shop', shopId, 'staff'],
    queryFn: () => listStaff(shopId!),
    enabled: Boolean(shopId),
  });

  async function refresh() {
    if (!shopId) return;
    await queryClient.invalidateQueries({ queryKey: ['partner', 'shop', shopId, 'staff'] });
  }

  async function handleAddStaff(e: React.FormEvent) {
    e.preventDefault();
    if (!shopId) return;
    setError(null);
    setNotice(null);

    if (!name.trim()) {
      setError('Enter the staff member name.');
      return;
    }
    if (!/^[0-9]{10}$/.test(phone.trim())) {
      setError('Phone must be a 10-digit number.');
      return;
    }
    if (tempPassword.length < 8) {
      setError('Temporary password must be at least 8 characters.');
      return;
    }

    setAdding(true);
    try {
      await addStaff(shopId, {
        name: name.trim(),
        phone: phone.trim(),
        email: email.trim() || null,
        temporaryPassword: tempPassword,
      });
      setName('');
      setPhone('');
      setEmail('');
      setTempPassword('');
      setNotice('Staff account created. They will be asked to change the password on first login.');
      await refresh();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not add staff. Please try again.');
    } finally {
      setAdding(false);
    }
  }

  async function handleResetPassword() {
    if (!shopId || !resetTarget) return;
    if (resetPassword.length < 8) {
      setError('Temporary password must be at least 8 characters.');
      return;
    }
    setError(null);
    setNotice(null);
    setBusyUserId(resetTarget.userId);
    try {
      await updateStaff(shopId, resetTarget.userId, { temporaryPassword: resetPassword });
      setNotice(`Temporary password reset for ${resetTarget.name}. Active sessions were signed out.`);
      setResetTarget(null);
      setResetPassword('');
      await refresh();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not reset password. Please try again.');
    } finally {
      setBusyUserId(null);
    }
  }

  async function handleToggleActive(member: StaffMember, active: boolean) {
    if (!shopId) return;
    setError(null);
    setNotice(null);
    setBusyUserId(member.userId);
    try {
      await updateStaff(shopId, member.userId, { active });
      setNotice(
        active
          ? `${member.name} has been reactivated.`
          : `${member.name} has been deactivated and signed out.`,
      );
      setDeactivateTarget(null);
      await refresh();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not update staff status. Please try again.');
    } finally {
      setBusyUserId(null);
    }
  }

  if (mineQuery.isLoading) {
    return (
      <AppShell title="Staff" description="Loading your team...">
        <Card className="h-28 animate-pulse bg-[var(--sky-soft)]" aria-busy="true">{null}</Card>
      </AppShell>
    );
  }

  if (!shopId) {
    return (
      <AppShell title="Staff">
        <Card className="space-y-3 text-center">
          <p className="text-sm text-[var(--mut)]">Register your shop first before adding staff.</p>
          <Link
            to="/partner/onboarding"
            className="safora-btn-primary inline-flex min-h-[48px] items-center justify-center rounded-[11px] px-5 text-sm font-semibold no-underline"
          >
            Register your shop
          </Link>
        </Card>
      </AppShell>
    );
  }

  const members = staffQuery.data?.items ?? [];

  return (
    <AppShell
      title="Staff"
      description="Add team members who can run your live queue. Staff only see the queue and their own account."
    >
      <div className="space-y-5">
        {error && <Alert tone="error">{error}</Alert>}
        {notice && <Alert tone="success">{notice}</Alert>}

        <Card className="space-y-4">
          <h2 className="text-lg font-bold text-[var(--ink)]">Add staff member</h2>
          <form onSubmit={handleAddStaff} className="space-y-3">
            <div className="grid gap-3 sm:grid-cols-2">
              <Input
                label="Full name"
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="Ravi Kumar"
                required
              />
              <Input
                label="Phone (10 digits)"
                inputMode="numeric"
                maxLength={10}
                value={phone}
                onChange={(e) => setPhone(e.target.value.replace(/\D/g, ''))}
                placeholder="9999988888"
                required
              />
            </div>
            <div className="grid gap-3 sm:grid-cols-2">
              <Input
                label="Email (optional)"
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="Optional"
              />
              <PasswordInput
                label="Temporary password"
                value={tempPassword}
                onChange={(e) => setTempPassword(e.target.value)}
                placeholder="At least 8 characters"
                required
              />
            </div>
            <div className="flex justify-end">
              <Button type="submit" isLoading={adding} className="min-h-[48px]">
                Add staff account
              </Button>
            </div>
          </form>
        </Card>

        <div className="space-y-3">
          <h2 className="text-lg font-bold text-[var(--ink)]">Team ({members.length})</h2>
          {staffQuery.isLoading ? (
            <Card className="h-24 animate-pulse bg-[var(--sky-soft)]" aria-busy="true">{null}</Card>
          ) : staffQuery.isError ? (
            <Alert tone="error" title="Could not load staff">
              <Button type="button" variant="secondary" onClick={() => void refresh()}>
                Try again
              </Button>
            </Alert>
          ) : members.length === 0 ? (
            <Card className="py-8 text-center text-sm text-[var(--mut)]">
              No staff accounts yet. Add your first team member above.
            </Card>
          ) : (
            members.map((m) => (
              <Card key={m.userId} className="space-y-3">
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <h3 className="text-base font-bold text-[var(--ink)]">{m.name}</h3>
                      <StatusBadge tone={m.active ? 'ok' : 'neutral'} label={m.active ? 'Active' : 'Inactive'} />
                      {m.mustChangePassword && <StatusBadge tone="warn" label="Temp password" />}
                    </div>
                    <p className="mt-1 text-sm text-[var(--mut)]">
                      {m.phone}
                      {m.email ? ` · ${m.email}` : ''}
                    </p>
                  </div>
                </div>
                <div className="flex flex-wrap gap-2">
                  <Button
                    type="button"
                    variant="secondary"
                    disabled={busyUserId === m.userId}
                    onClick={() => {
                      setResetPassword('');
                      setResetTarget(m);
                    }}
                  >
                    Reset password
                  </Button>
                  {m.active ? (
                    <Button
                      type="button"
                      variant="danger"
                      disabled={busyUserId === m.userId}
                      onClick={() => setDeactivateTarget(m)}
                    >
                      Deactivate
                    </Button>
                  ) : (
                    <Button
                      type="button"
                      variant="secondary"
                      isLoading={busyUserId === m.userId}
                      onClick={() => void handleToggleActive(m, true)}
                    >
                      Reactivate
                    </Button>
                  )}
                </div>
              </Card>
            ))
          )}
        </div>
      </div>

      <ConfirmDialog
        open={resetTarget !== null}
        title={resetTarget ? `Reset password for ${resetTarget.name}` : 'Reset password'}
        description="They will be signed out everywhere and forced to choose a new password at next login."
        confirmLabel="Save temporary password"
        loading={resetTarget !== null && busyUserId === resetTarget.userId}
        onClose={() => {
          setResetTarget(null);
          setResetPassword('');
        }}
        onConfirm={() => void handleResetPassword()}
      >
        <PasswordInput
          label="New temporary password"
          value={resetPassword}
          onChange={(e) => setResetPassword(e.target.value)}
          placeholder="At least 8 characters"
          required
        />
      </ConfirmDialog>

      <ConfirmDialog
        open={deactivateTarget !== null}
        title={deactivateTarget ? `Deactivate ${deactivateTarget.name}?` : 'Deactivate staff?'}
        description="Their active sessions will be signed out immediately. You can reactivate them later."
        confirmLabel="Confirm deactivate"
        confirmVariant="danger"
        loading={deactivateTarget !== null && busyUserId === deactivateTarget.userId}
        onClose={() => setDeactivateTarget(null)}
        onConfirm={() => {
          if (deactivateTarget) void handleToggleActive(deactivateTarget, false);
        }}
      />
    </AppShell>
  );
}
