import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { ApiError } from '../lib/apiClient';
import { roleHomePath } from '../lib/types';
import { AppShell } from '../components/AppShell';
import { WaveHeader } from '../components/WaveHeader';
import { Alert, Button, Card, PasswordInput, StatusBadge } from '../components/ui';

export function ChangePasswordPage() {
  const { user, changePassword, logout } = useAuth();
  const navigate = useNavigate();

  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [signingOut, setSigningOut] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setErrorMessage(null);

    const nextFields: Record<string, string> = {};
    if (!currentPassword) {
      nextFields.currentPassword = 'Enter your current or temporary password.';
    }
    if (newPassword.length < 8) {
      nextFields.newPassword = 'New password must be at least 8 characters.';
    }
    if (confirmPassword !== newPassword) {
      nextFields.confirmPassword = 'Passwords do not match.';
    }
    if (Object.keys(nextFields).length > 0) {
      setFieldErrors(nextFields);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      await changePassword({ currentPassword, newPassword });
      setCurrentPassword('');
      setNewPassword('');
      setConfirmPassword('');
      navigate(user ? roleHomePath(user.role) : '/', { replace: true });
    } catch (err) {
      if (err instanceof ApiError) {
        setFieldErrors(err.fields);
        setErrorMessage(err.message);
      } else {
        setErrorMessage('Could not update your password. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  const formCard = (
    <Card animated className="w-full max-w-md space-y-5">
      {errorMessage && <Alert tone="error">{errorMessage}</Alert>}

      <form onSubmit={(e) => void handleSubmit(e)} noValidate className="space-y-4">
        <PasswordInput
          label={user?.mustChangePassword ? 'Temporary password' : 'Current password'}
          name="currentPassword"
          autoComplete="current-password"
          value={currentPassword}
          onChange={(e) => setCurrentPassword(e.target.value)}
          error={fieldErrors.currentPassword}
        />

        <PasswordInput
          label="New password"
          name="newPassword"
          autoComplete="new-password"
          hint="At least 8 characters."
          value={newPassword}
          onChange={(e) => setNewPassword(e.target.value)}
          error={fieldErrors.newPassword}
        />

        <PasswordInput
          label="Confirm new password"
          name="confirmPassword"
          autoComplete="new-password"
          value={confirmPassword}
          onChange={(e) => setConfirmPassword(e.target.value)}
          error={fieldErrors.confirmPassword}
        />

        <Button type="submit" isLoading={submitting} className="w-full">
          {submitting ? 'Updating…' : 'Save new password'}
        </Button>
      </form>

      {user?.mustChangePassword && (
        <div className="border-t border-[var(--line)] pt-4">
          <Button
            variant="secondary"
            className="w-full"
            isLoading={signingOut}
            onClick={async () => {
              setErrorMessage(null);
              setSigningOut(true);
              try {
                await logout();
                navigate('/login', { replace: true });
              } catch {
                setErrorMessage('Could not sign out. Please try again.');
              } finally {
                setSigningOut(false);
              }
            }}
          >
            {signingOut ? 'Signing out…' : 'Sign out'}
          </Button>
        </div>
      )}
    </Card>
  );

  // Forced password change uses the focused centered single-column screen; voluntary change uses AppShell.
  if (user?.mustChangePassword) {
    return (
      <div className="min-h-svh bg-[var(--bg)]">
        <WaveHeader compact centered showAuthActions={false}>
          <div className="space-y-3">
            <div className="flex justify-center">
              <StatusBadge tone="warn" label="Action required" />
            </div>
            <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)] sm:text-4xl">
              Update your password
            </h1>
            <p className="mx-auto max-w-[38ch] text-sm text-[var(--mut)] sm:text-base">
              Your account uses a temporary password. Set a new password before continuing.
            </p>
          </div>
        </WaveHeader>

        <main className="relative z-10 mx-auto -mt-12 max-w-md px-5 pb-16">{formCard}</main>
      </div>
    );
  }

  return (
    <AppShell
      title="Update your password"
      description="Choose a strong password with at least 8 characters."
    >
      {formCard}
    </AppShell>
  );
}
