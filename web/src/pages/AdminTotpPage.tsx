import { useState, type FormEvent } from 'react';
import { Link, Navigate, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { ApiError } from '../lib/apiClient';
import { roleHomePath } from '../lib/types';
import { WaveHeader } from '../components/WaveHeader';
import { SiteFooter } from '../components/SiteFooter';
import { Alert, Button, Card, Input, StatusBadge } from '../components/ui';

export function AdminTotpPage() {
  const { user, mfaChallengeToken, verifyAdminTotp, clearMfaChallenge } = useAuth();
  const navigate = useNavigate();
  const [code, setCode] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [isWakingError, setIsWakingError] = useState(false);
  const [fieldError, setFieldError] = useState<string | undefined>();

  // Check authenticated user first so clearing mfaChallengeToken after verify doesn't bounce to /login.
  if (user) {
    return <Navigate to={user.mustChangePassword ? '/change-password' : roleHomePath(user.role)} replace />;
  }

  if (!mfaChallengeToken) {
    return <Navigate to="/login" replace />;
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setErrorMessage(null);
    setIsWakingError(false);

    const trimmed = code.trim();
    if (!/^[0-9]{6}$/.test(trimmed)) {
      setFieldError('Enter the 6-digit code from your authenticator app.');
      return;
    }

    setFieldError(undefined);
    setSubmitting(true);
    try {
      const nextUser = await verifyAdminTotp(trimmed);
      navigate(roleHomePath(nextUser.role), { replace: true });
    } catch (err) {
      if (err instanceof ApiError) {
        setIsWakingError(err.isWakingUp);
        setFieldError(err.fields.code);
        setErrorMessage(err.message);
      } else {
        setErrorMessage('Verification failed. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="flex min-h-svh flex-col bg-[var(--bg)]">
      <WaveHeader compact centered showAuthActions={false}>
        <div className="space-y-3">
          <div className="flex justify-center">
            <StatusBadge tone="blue" label="Admin two-step verification" />
          </div>
          <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)] sm:text-4xl">
            Enter authenticator code
          </h1>
          <p className="mx-auto max-w-[38ch] text-sm text-[var(--mut)] sm:text-base">
            Open your authenticator app and enter the 6-digit verification code to finish logging in.
          </p>
        </div>
      </WaveHeader>

      <main className="relative z-10 mx-auto -mt-12 w-full max-w-md flex-1 px-5 pb-16">
        <Card animated className="space-y-5">
          {errorMessage && (
            <Alert tone={isWakingError ? 'warning' : 'error'} title={isWakingError ? 'Server is waking up' : undefined}>
              {errorMessage}
            </Alert>
          )}

          <form onSubmit={(e) => void handleSubmit(e)} noValidate className="space-y-4">
            <Input
              label="6-digit TOTP code"
              name="code"
              type="text"
              inputMode="numeric"
              autoComplete="one-time-code"
              maxLength={6}
              placeholder="123456"
              value={code}
              onChange={(e) => setCode(e.target.value.replace(/[^0-9]/g, '').slice(0, 6))}
              error={fieldError}
            />

            <Button type="submit" isLoading={submitting} className="w-full">
              {submitting ? 'Verifying…' : 'Verify and login'}
            </Button>
          </form>

          <p className="border-t border-[var(--line)] pt-4 text-center text-sm text-[var(--mut)]">
            <Link
              to="/login"
              onClick={clearMfaChallenge}
              className="font-semibold text-[var(--blue)] hover:underline"
            >
              Back to login
            </Link>
          </p>
        </Card>
      </main>

      <SiteFooter />
    </div>
  );
}
