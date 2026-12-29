import { createContext, useCallback, useContext, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { apiRequest, ApiError } from '../lib/apiClient';
import {
  isMfaChallenge,
  type AuthResponse,
  type ChangePasswordRequest,
  type LoginRequest,
  type LoginResponse,
  type RegisterRequest,
  type UserProfile,
  type VerifyTotpRequest,
} from '../lib/types';

export const ME_QUERY_KEY = ['auth', 'me'] as const;

interface AuthContextValue {
  user: UserProfile | null;
  isLoading: boolean;
  isWakingError: boolean;
  mfaChallengeToken: string | null;
  clearMfaChallenge: () => void;
  retrySession: () => Promise<void>;
  register: (payload: Omit<RegisterRequest, 'clientType'>) => Promise<UserProfile>;
  login: (
    payload: Omit<LoginRequest, 'clientType'>,
  ) => Promise<{ mfaRequired: true } | { mfaRequired: false; user: UserProfile }>;
  verifyAdminTotp: (code: string) => Promise<UserProfile>;
  changePassword: (payload: ChangePasswordRequest) => Promise<void>;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const queryClient = useQueryClient();
  // Kept strictly in memory so no challenge token ever touches localStorage/sessionStorage.
  const [mfaChallengeToken, setMfaChallengeToken] = useState<string | null>(null);

  const meQuery = useQuery<UserProfile | null, ApiError>({
    queryKey: ME_QUERY_KEY,
    queryFn: async () => {
      try {
        return await apiRequest<UserProfile>('/users/me');
      } catch (err) {
        if (err instanceof ApiError && err.status === 401) {
          return null;
        }
        throw err;
      }
    },
    staleTime: 60_000,
    retry: false,
  });

  const retrySession = useCallback(async () => {
    await meQuery.refetch();
  }, [meQuery]);

  const register = useCallback(
    async (payload: Omit<RegisterRequest, 'clientType'>): Promise<UserProfile> => {
      const response = await apiRequest<AuthResponse>('/auth/register', {
        method: 'POST',
        body: { ...payload, clientType: 'WEB' },
        skipAuthRefresh: true,
      });
      setMfaChallengeToken(null);
      queryClient.setQueryData(ME_QUERY_KEY, response.user);
      return response.user;
    },
    [queryClient],
  );

  const login = useCallback(
    async (
      payload: Omit<LoginRequest, 'clientType'>,
    ): Promise<{ mfaRequired: true } | { mfaRequired: false; user: UserProfile }> => {
      const response = await apiRequest<LoginResponse>('/auth/login', {
        method: 'POST',
        body: { ...payload, clientType: 'WEB' },
        skipAuthRefresh: true,
      });
      if (isMfaChallenge(response)) {
        setMfaChallengeToken(response.mfaChallengeToken);
        return { mfaRequired: true };
      }
      setMfaChallengeToken(null);
      queryClient.setQueryData(ME_QUERY_KEY, response.user);
      return { mfaRequired: false, user: response.user };
    },
    [queryClient],
  );

  const verifyAdminTotp = useCallback(
    async (code: string): Promise<UserProfile> => {
      if (!mfaChallengeToken) {
        throw new ApiError(401, {
          code: 'INVALID_TOKEN',
          message: 'Your sign-in session expired. Please enter your password again.',
          fields: {},
        });
      }
      const body: VerifyTotpRequest = {
        mfaChallengeToken,
        code,
        clientType: 'WEB',
      };
      const response = await apiRequest<AuthResponse>('/auth/admin/verify-totp', {
        method: 'POST',
        body,
        skipAuthRefresh: true,
      });
      setMfaChallengeToken(null);
      queryClient.setQueryData(ME_QUERY_KEY, response.user);
      return response.user;
    },
    [mfaChallengeToken, queryClient],
  );

  const changePassword = useCallback(
    async (payload: ChangePasswordRequest): Promise<void> => {
      await apiRequest<{ message: string }>('/auth/change-password', {
        method: 'POST',
        body: payload,
      });
      await queryClient.invalidateQueries({ queryKey: ME_QUERY_KEY });
      await queryClient.refetchQueries({ queryKey: ME_QUERY_KEY });
    },
    [queryClient],
  );

  const logout = useCallback(async (): Promise<void> => {
    try {
      await apiRequest<void>('/auth/logout', {
        method: 'POST',
        body: {},
        skipAuthRefresh: true,
      });
    } catch {
      // Clear local session state even if network/server fails during sign-out.
    } finally {
      setMfaChallengeToken(null);
      queryClient.setQueryData(ME_QUERY_KEY, null);
      queryClient.clear();
    }
  }, [queryClient]);

  const clearMfaChallenge = useCallback(() => {
    setMfaChallengeToken(null);
  }, []);

  const value = useMemo<AuthContextValue>(
    () => ({
      user: meQuery.data ?? null,
      isLoading: meQuery.isLoading,
      isWakingError: meQuery.error instanceof ApiError && meQuery.error.isWakingUp,
      mfaChallengeToken,
      clearMfaChallenge,
      retrySession,
      register,
      login,
      verifyAdminTotp,
      changePassword,
      logout,
    }),
    [
      meQuery.data,
      meQuery.isLoading,
      meQuery.error,
      mfaChallengeToken,
      clearMfaChallenge,
      retrySession,
      register,
      login,
      verifyAdminTotp,
      changePassword,
      logout,
    ],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside AuthProvider.');
  }
  return ctx;
}
