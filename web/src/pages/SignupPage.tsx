import { useState, type FormEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { ApiError } from '../lib/apiClient';
import { roleHomePath } from '../lib/types';
import { WaveHeader } from '../components/WaveHeader';
import { SiteFooter } from '../components/SiteFooter';
import { PrivacyNoticeDialog } from '../components/PrivacyNoticeDialog';
import { Alert, Button, Card, Input, PasswordInput } from '../components/ui';

export function SignupPage() {
  const { register } = useAuth();
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const initialRole = searchParams.get('role') === 'OWNER' ? 'OWNER' : 'CUSTOMER';

  const [role, setRole] = useState<'CUSTOMER' | 'OWNER'>(initialRole);
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [privacyAccepted, setPrivacyAccepted] = useState(false);
  const [privacyOpen, setPrivacyOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [isWakingError, setIsWakingError] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setErrorMessage(null);
    setIsWakingError(false);

    const nextFields: Record<string, string> = {};
    if (!name.trim()) {
      nextFields.name = 'Enter your full name.';
    }
    if (!/^[0-9]{10}$/.test(phone.trim())) {
      nextFields.phone = 'Must be a 10-digit number.';
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) {
      nextFields.email = 'Enter a valid email address.';
    }
    if (password.length < 8) {
      nextFields.password = 'Password must be at least 8 characters.';
    }
    if (!privacyAccepted) {
      nextFields.privacyAccepted = 'Accept the draft privacy notice to continue.';
    }
    if (Object.keys(nextFields).length > 0) {
      setFieldErrors(nextFields);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      const user = await register({
        name: name.trim(),
        phone: phone.trim(),
        email: email.trim(),
        password,
        role,
        privacyAccepted,
      });
      navigate(roleHomePath(user.role), { replace: true });
    } catch (err) {
      if (err instanceof ApiError) {
        setIsWakingError(err.isWakingUp);
        setFieldErrors(err.fields);
        setErrorMessage(err.message);
      } else {
        setErrorMessage('Unable to signup right now. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="flex min-h-svh flex-col bg-[var(--bg)]">
      <WaveHeader compact centered showAuthActions={false}>
        <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)] sm:text-4xl">Signup</h1>
        <p className="mx-auto mt-2 max-w-[38ch] text-sm text-[var(--mut)] sm:text-base">
          Signup as a customer to book washes, or as a shop owner to manage your wash queue.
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
            <fieldset className="space-y-2">
              <legend className="text-sm font-semibold text-[var(--ink)]">Account type</legend>
              <div className="grid grid-cols-2 gap-2">
                {(['CUSTOMER', 'OWNER'] as const).map((option) => {
                  const active = role === option;
                  return (
                    <button
                      key={option}
                      type="button"
                      aria-pressed={active}
                      onClick={() => setRole(option)}
                      className={`min-h-[44px] rounded-[11px] border px-3 text-sm font-semibold transition-colors ${
                        active
                          ? 'border-[var(--blue)] bg-[var(--blue)] text-white'
                          : 'border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]'
                      }`}
                    >
                      {option === 'CUSTOMER' ? 'Customer' : 'Shop owner'}
                    </button>
                  );
                })}
              </div>
            </fieldset>

            <Input
              label="Full name"
              name="name"
              autoComplete="name"
              placeholder="Aarav Patel"
              value={name}
              onChange={(e) => setName(e.target.value)}
              error={fieldErrors.name}
            />

            <Input
              label="Mobile number"
              name="phone"
              type="tel"
              inputMode="numeric"
              autoComplete="tel"
              maxLength={10}
              placeholder="9876543210"
              hint="10 digits, without country code."
              value={phone}
              onChange={(e) => setPhone(e.target.value.replace(/[^0-9]/g, '').slice(0, 10))}
              error={fieldErrors.phone}
            />

            <Input
              label="Email address"
              name="email"
              type="email"
              autoComplete="email"
              placeholder="you@example.com"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              error={fieldErrors.email}
            />

            <PasswordInput
              label="Password"
              name="password"
              autoComplete="new-password"
              hint="At least 8 characters."
              placeholder="Create a password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              error={fieldErrors.password}
            />

            <div className="space-y-1">
              <label className="flex min-h-[44px] cursor-pointer items-start gap-2.5 text-sm text-[var(--ink)]">
                <input
                  type="checkbox"
                  checked={privacyAccepted}
                  onChange={(e) => setPrivacyAccepted(e.target.checked)}
                  aria-invalid={fieldErrors.privacyAccepted ? true : undefined}
                  className="mt-1 h-4 w-4 accent-[var(--blue)]"
                />
                <span>
                  I have read the{' '}
                  <button
                    type="button"
                    onClick={() => setPrivacyOpen(true)}
                    className="font-semibold text-[var(--blue)] underline underline-offset-2"
                  >
                    privacy notice (draft for testing)
                  </button>
                  .
                </span>
              </label>
              {fieldErrors.privacyAccepted && (
                <p role="alert" className="text-xs font-semibold text-[var(--danger)]">
                  {fieldErrors.privacyAccepted}
                </p>
              )}
            </div>

            <Button type="submit" isLoading={submitting} className="w-full">
              {submitting ? 'Signing up…' : 'Signup'}
            </Button>
          </form>

          <p className="border-t border-[var(--line)] pt-4 text-center text-sm text-[var(--mut)]">
            Already have an account?{' '}
            <Link to="/login" className="font-semibold text-[var(--blue)] hover:underline">
              Login
            </Link>
          </p>
        </Card>
      </main>

      <PrivacyNoticeDialog open={privacyOpen} onClose={() => setPrivacyOpen(false)} />
      <SiteFooter />
    </div>
  );
}
