import { Navigate, useLocation } from 'react-router-dom';
import { useAuth } from './AuthContext';
import { roleHomePath, type UserRole } from '../lib/types';
import { Alert, Button, Card, Spinner } from '../components/ui';

interface ProtectedRouteProps {
  children: React.ReactNode;
  allowedRoles?: UserRole[];
  allowMustChangePassword?: boolean;
}

export function ProtectedRoute({
  children,
  allowedRoles,
  allowMustChangePassword = false,
}: ProtectedRouteProps) {
  const { user, isLoading, sessionError, retrySession } = useAuth();
  const location = useLocation();

  if (isLoading) {
    return (
      <div className="mx-auto flex min-h-[60svh] max-w-md items-center justify-center px-5">
        <Card className="flex w-full flex-col items-center gap-4 text-center">
          <Spinner label="Checking your session" />
          <p className="text-sm text-[var(--mut)]">Checking your session…</p>
        </Card>
      </div>
    );
  }

  if (sessionError && !user) {
    const isWaking = sessionError.isWakingUp;
    return (
      <div className="mx-auto flex min-h-[60svh] max-w-md items-center justify-center px-5">
        <Card className="w-full space-y-4">
          <Alert
            tone={isWaking ? 'warning' : 'error'}
            title={isWaking ? 'Server is waking up' : 'Could not verify session'}
          >
            {isWaking
              ? 'Our server is waking up after being idle. Wait a moment and try again.'
              : sessionError.message || 'Please check your connection and try again.'}
          </Alert>
          <Button className="w-full" onClick={() => void retrySession()}>
            Try again
          </Button>
        </Card>
      </div>
    );
  }

  if (!user) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }

  if (user.mustChangePassword && !allowMustChangePassword) {
    return <Navigate to="/change-password" replace />;
  }

  if (allowedRoles && !allowedRoles.includes(user.role)) {
    return <Navigate to={roleHomePath(user.role)} replace />;
  }

  return <>{children}</>;
}
