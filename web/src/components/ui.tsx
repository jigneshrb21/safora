import { forwardRef, useId, useState, type ButtonHTMLAttributes, type InputHTMLAttributes } from 'react';
import { motion } from 'framer-motion';

type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger';

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  isLoading?: boolean;
}

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(
  ({ variant = 'primary', isLoading = false, className = '', children, disabled, type = 'button', ...rest }, ref) => {
    const base =
      'inline-flex min-h-[44px] items-center justify-center gap-2 rounded-[11px] px-4 py-2.5 text-[0.95rem] font-semibold transition-colors active:scale-[0.97] disabled:cursor-not-allowed disabled:opacity-60';
    const styles: Record<ButtonVariant, string> = {
      primary: 'safora-btn-primary border-0',
      secondary: 'border border-[var(--line)] bg-white text-[var(--ink)] hover:bg-[var(--sky-soft)]',
      ghost: 'border border-transparent bg-transparent text-[var(--ink)] hover:bg-[var(--sky-soft)]',
      danger: 'border border-[var(--danger-line)] bg-[var(--danger-bg)] text-[var(--danger)] hover:bg-[#fee4e2]',
    };

    return (
      <button
        ref={ref}
        type={type}
        disabled={disabled || isLoading}
        aria-busy={isLoading || undefined}
        className={`${base} ${styles[variant]} ${className}`}
        {...rest}
      >
        {isLoading && <Spinner size="sm" label="Loading" />}
        <span>{children}</span>
      </button>
    );
  },
);
Button.displayName = 'Button';

export function Card({
  children,
  className = '',
  animated = false,
}: {
  children: React.ReactNode;
  className?: string;
  animated?: boolean;
}) {
  if (animated) {
    return (
      <motion.div
        initial={{ opacity: 0, y: 14 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ duration: 0.35, ease: 'easeOut' }}
        className={`safora-card p-5 sm:p-6 ${className}`}
      >
        {children}
      </motion.div>
    );
  }
  return <div className={`safora-card p-5 sm:p-6 ${className}`}>{children}</div>;
}

interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  label: string;
  error?: string;
  hint?: string;
}

export const Input = forwardRef<HTMLInputElement, InputProps>(
  ({ label, error, hint, id, className = '', ...rest }, ref) => {
    const generatedId = useId();
    const inputId = id ?? generatedId;
    const errorId = `${inputId}-error`;
    const hintId = `${inputId}-hint`;
    const describedBy = [hint ? hintId : null, error ? errorId : null].filter(Boolean).join(' ') || undefined;

    return (
      <div className="space-y-1.5">
        <label htmlFor={inputId} className="block text-sm font-semibold text-[var(--ink)]">
          {label}
        </label>
        <input
          ref={ref}
          id={inputId}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy}
          className={`min-h-[44px] w-full rounded-[11px] border bg-white px-3.5 py-2.5 text-[0.95rem] text-[var(--ink)] placeholder:text-[var(--mut)]/70 transition-colors ${
            error ? 'border-[var(--danger)]' : 'border-[var(--line)] hover:border-[#b7d3e8]'
          } ${className}`}
          {...rest}
        />
        {hint && !error && (
          <p id={hintId} className="text-xs text-[var(--mut)]">
            {hint}
          </p>
        )}
        {error && (
          <p id={errorId} role="alert" className="text-xs font-semibold text-[var(--danger)]">
            {error}
          </p>
        )}
      </div>
    );
  },
);
Input.displayName = 'Input';

export const PasswordInput = forwardRef<HTMLInputElement, Omit<InputProps, 'type'>>(
  ({ label, error, hint, id, className = '', ...rest }, ref) => {
    const [visible, setVisible] = useState(false);
    const generatedId = useId();
    const inputId = id ?? generatedId;
    const errorId = `${inputId}-error`;
    const hintId = `${inputId}-hint`;
    const describedBy = [hint ? hintId : null, error ? errorId : null].filter(Boolean).join(' ') || undefined;

    return (
      <div className="space-y-1.5">
        <label htmlFor={inputId} className="block text-sm font-semibold text-[var(--ink)]">
          {label}
        </label>
        <div className="relative">
          <input
            ref={ref}
            id={inputId}
            type={visible ? 'text' : 'password'}
            aria-invalid={error ? true : undefined}
            aria-describedby={describedBy}
            className={`min-h-[44px] w-full rounded-[11px] border bg-white py-2.5 pl-3.5 pr-20 text-[0.95rem] text-[var(--ink)] placeholder:text-[var(--mut)]/70 transition-colors ${
              error ? 'border-[var(--danger)]' : 'border-[var(--line)] hover:border-[#b7d3e8]'
            } ${className}`}
            {...rest}
          />
          <button
            type="button"
            onClick={() => setVisible((prev) => !prev)}
            className="absolute inset-y-0 right-1 my-auto inline-flex min-h-[38px] items-center rounded-lg px-2.5 text-xs font-semibold text-[var(--blue)] hover:bg-[var(--sky-soft)]"
            aria-label={visible ? 'Hide password' : 'Show password'}
          >
            {visible ? 'Hide' : 'Show'}
          </button>
        </div>
        {hint && !error && (
          <p id={hintId} className="text-xs text-[var(--mut)]">
            {hint}
          </p>
        )}
        {error && (
          <p id={errorId} role="alert" className="text-xs font-semibold text-[var(--danger)]">
            {error}
          </p>
        )}
      </div>
    );
  },
);
PasswordInput.displayName = 'PasswordInput';

type AlertTone = 'info' | 'warning' | 'error' | 'success';

export function Alert({
  tone = 'info',
  title,
  children,
}: {
  tone?: AlertTone;
  title?: string;
  children: React.ReactNode;
}) {
  const styles: Record<AlertTone, string> = {
    info: 'border-[var(--line)] bg-[var(--sky-soft)] text-[var(--ink)]',
    warning: 'border-[var(--warn-line)] bg-[var(--warn-bg)] text-[var(--warn)]',
    error: 'border-[var(--danger-line)] bg-[var(--danger-bg)] text-[var(--danger)]',
    success: 'border-[var(--ok-line)] bg-[var(--ok-bg)] text-[var(--ok)]',
  };
  const labels: Record<AlertTone, string> = {
    info: 'Info',
    warning: 'Notice',
    error: 'Error',
    success: 'Done',
  };
  const role = tone === 'error' ? 'alert' : 'status';

  return (
    <div role={role} className={`rounded-[14px] border p-3.5 text-sm ${styles[tone]}`}>
      <p className="font-semibold">{title ?? labels[tone]}</p>
      <div className="mt-0.5 leading-relaxed">{children}</div>
    </div>
  );
}

export function StatusBadge({
  tone = 'neutral',
  label,
}: {
  tone?: 'neutral' | 'blue' | 'aqua' | 'ok' | 'warn' | 'danger';
  label: string;
}) {
  const styles = {
    neutral: 'border-[var(--line)] bg-[var(--bg)] text-[var(--ink)]',
    blue: 'border-[#c4ddff] bg-[#eef6ff] text-[var(--blue)]',
    aqua: 'border-[#a6e7f0] bg-[#e9fafd] text-[#0c6b7a]',
    ok: 'border-[var(--ok-line)] bg-[var(--ok-bg)] text-[var(--ok)]',
    warn: 'border-[var(--warn-line)] bg-[var(--warn-bg)] text-[var(--warn)]',
    danger: 'border-[var(--danger-line)] bg-[var(--danger-bg)] text-[var(--danger)]',
  };
  const dots = {
    neutral: 'bg-[var(--mut)]',
    blue: 'bg-[var(--blue)]',
    aqua: 'bg-[var(--aqua)]',
    ok: 'bg-[var(--ok)]',
    warn: 'bg-[var(--warn)]',
    danger: 'bg-[var(--danger)]',
  };

  return (
    <span className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-semibold ${styles[tone]}`}>
      <span aria-hidden="true" className={`h-2 w-2 rounded-full ${dots[tone]}`} />
      <span>{label}</span>
    </span>
  );
}

export function Spinner({ size = 'md', label = 'Loading' }: { size?: 'sm' | 'md'; label?: string }) {
  const dim = size === 'sm' ? 'h-4 w-4 border-2' : 'h-7 w-7 border-[3px]';
  return (
    <span
      role="status"
      aria-label={label}
      className={`inline-block animate-spin rounded-full border-[var(--aqua)] border-t-transparent ${dim}`}
    />
  );
}
