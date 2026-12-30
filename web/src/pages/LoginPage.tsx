import { useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { ApiError } from '../lib/apiClient';
import { roleHomePath } from '../lib/types';
import { WaveHeader } from '../components/WaveHeader';
import { SiteFooter } from '../components/SiteFooter';
import { Alert, Button, Card, Input, PasswordInput } from '../components/ui';

export function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const fromPath = (location.state as { from?: string } | null)?.from;

  const [identifier, setIdentifier] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [isWakingError, setIsWakingError] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setErrorMessage(null);
    setIsWakingError(false);

    const nextFields: Record<string, string> = {};
    if (!identifier.trim()) {
      nextFields.identifier = 'Enter your 10-digit phone number or email address.';
    }
    if (!password) {
      nextFields.password = 'Enter your password.';
    }
    if (Object.keys(nextFields).length > 0) {
      setFieldErrors(nextFields);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      const outcome = await login({ identifier: identifier.trim(), password });
      if (outcome.mfaRequired) {
        navigate('/login/admin-totp', { replace: true });
        return;
      }
      if (outcome.user.mustChangePassword) {
        navigate('/change-password', { replace: true });
        return;
      }
      const target = fromPath && fromPath !== '/login' ? fromPath : roleHomePath(outcome.user.role);
      navigate(target, { replace: true });
    } catch (err) {
      if (err instanceof ApiError) {
        setIsWakingError(err.isWakingUp);
        setFieldErrors(err.fields);
        setErrorMessage(err.message);
      } else {
        setErrorMessage('Unable to login right now. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="flex min-h-svh flex-col bg-[var(--bg)]">
      <WaveHeader compact centered showAuthActions={false}>
        <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)] sm:text-4xl">Login</h1>
        <p className="mx-auto mt-2 max-w-[38ch] text-sm text-[var(--mut)] sm:text-base">
          Use your phone number or email address to access your Safora account.
        </p>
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
              label="Phone or email"
              name="identifier"
              type="text"
              autoComplete="username"
              placeholder="9876543210 or you@example.com"
              value={identifier}
              onChange={(e) => setIdentifier(e.target.value)}
              error={fieldErrors.identifier}
            />

            <PasswordInput
              label="Password"
              name="password"
              autoComplete="current-password"
              placeholder="Enter your password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              error={fieldErrors.password}
            />

            <Button type="submit" isLoading={submitting} className="w-full">
              {submitting ? 'Logging in…' : 'Login'}
            </Button>
          </form>

          <p className="border-t border-[var(--line)] pt-4 text-center text-sm text-[var(--mut)]">
            New to Safora?{' '}
            <Link to="/signup" className="font-semibold text-[var(--blue)] hover:underline">
              Signup
            </Link>
          </p>
        </Card>
      </main>

      <SiteFooter />
    </div>
  );
}
