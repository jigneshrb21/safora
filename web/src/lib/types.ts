export type UserRole = 'CUSTOMER' | 'STAFF' | 'OWNER' | 'ADMIN';
export type UserStatus = 'ACTIVE' | 'SUSPENDED' | 'DELETED';

export interface UserProfile {
  id: string;
  name: string;
  phone: string;
  email: string | null;
  role: UserRole;
  status: UserStatus;
  mustChangePassword: boolean;
  privacyAcceptedAt: string | null;
  shopId: string | null;
}

export interface ApiErrorBody {
  code: string;
  message: string;
  fields: Record<string, string>;
}

export interface AuthResponse {
  user: UserProfile;
  expiresInSeconds: number;
}

export interface MfaChallengeResponse {
  mfaRequired: true;
  mfaChallengeToken: string;
}

export type LoginResponse = AuthResponse | MfaChallengeResponse;

export function isMfaChallenge(response: LoginResponse): response is MfaChallengeResponse {
  return 'mfaRequired' in response && response.mfaRequired === true;
}

export interface RegisterRequest {
  name: string;
  phone: string;
  email: string;
  password: string;
  role: 'CUSTOMER' | 'OWNER';
  privacyAccepted: boolean;
  clientType: 'WEB';
}

export interface LoginRequest {
  identifier: string;
  password: string;
  clientType: 'WEB';
}

export interface VerifyTotpRequest {
  mfaChallengeToken: string;
  code: string;
  clientType: 'WEB';
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}

export function roleHomePath(role: UserRole): string {
  switch (role) {
    case 'CUSTOMER':
      return '/app';
    case 'OWNER':
    case 'STAFF':
      return '/partner';
    case 'ADMIN':
      return '/admin';
  }
}
