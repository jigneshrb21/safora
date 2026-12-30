import { useState } from 'react';
import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MotionConfig } from 'framer-motion';
import { AuthProvider } from './auth/AuthContext';
import { ProtectedRoute } from './auth/ProtectedRoute';
import { WakingUpBanner } from './components/WakingUpBanner';
import { LandingPage } from './pages/LandingPage';
import { LoginPage } from './pages/LoginPage';
import { AdminTotpPage } from './pages/AdminTotpPage';
import { SignupPage } from './pages/SignupPage';
import { ChangePasswordPage } from './pages/ChangePasswordPage';
import { AccountPage } from './pages/AccountPage';
import { CustomerShopsPage } from './pages/CustomerShopsPage';
import { CustomerShopDetailPage } from './pages/CustomerShopDetailPage';
import { CustomerBookingsPage } from './pages/CustomerBookingsPage';
import { CustomerBookingDetailPage } from './pages/CustomerBookingDetailPage';
import { CustomerVehiclesPage } from './pages/CustomerVehiclesPage';
import { PublicTrackingPage, PublicWalkInPage } from './pages/PublicWalkInPages';
import { PartnerOnboardingPage } from './pages/PartnerOnboardingPage';
import { PartnerQueuePage } from './pages/PartnerQueuePage';
import { OwnerShopPage } from './pages/OwnerShopPage';
import { OwnerStaffPage } from './pages/OwnerStaffPage';
import { OwnerEarningsPage } from './pages/OwnerEarningsPage';
import { AdminShopsPage } from './pages/AdminShopsPage';
import { AdminShopDetailPage } from './pages/AdminShopDetailPage';
import {
  PrivacyPage,
  RefundPolicyPage,
  SupportPage,
  TermsPage,
} from './pages/PublicInfoPages';
import { NotFoundPage } from './pages/RoleHomePages';

function createQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: {
        refetchOnWindowFocus: false,
      },
    },
  });
}

export function AppRoutes() {
  return (
    <>
      <WakingUpBanner />
      <Routes>
        <Route path="/" element={<LandingPage />} />
        <Route path="/login" element={<LoginPage />} />
        <Route path="/login/admin-totp" element={<AdminTotpPage />} />
        <Route path="/signup" element={<SignupPage />} />
        <Route path="/support" element={<SupportPage />} />
        <Route path="/privacy" element={<PrivacyPage />} />
        <Route path="/terms" element={<TermsPage />} />
        <Route path="/refund-policy" element={<RefundPolicyPage />} />
        <Route path="/walk-in/:shopId" element={<PublicWalkInPage />} />
        <Route path="/track/:trackingToken" element={<PublicTrackingPage />} />

        <Route
          path="/account"
          element={
            <ProtectedRoute>
              <AccountPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/change-password"
          element={
            <ProtectedRoute allowMustChangePassword>
              <ChangePasswordPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/app"
          element={
            <ProtectedRoute allowedRoles={['CUSTOMER']}>
              <CustomerShopsPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/app/shops/:shopId"
          element={
            <ProtectedRoute allowedRoles={['CUSTOMER']}>
              <CustomerShopDetailPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/app/bookings"
          element={
            <ProtectedRoute allowedRoles={['CUSTOMER']}>
              <CustomerBookingsPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/app/bookings/:bookingId"
          element={
            <ProtectedRoute allowedRoles={['CUSTOMER']}>
              <CustomerBookingDetailPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/app/vehicles"
          element={
            <ProtectedRoute allowedRoles={['CUSTOMER']}>
              <CustomerVehiclesPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/partner"
          element={
            <ProtectedRoute allowedRoles={['OWNER', 'STAFF']}>
              <PartnerQueuePage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/partner/onboarding"
          element={
            <ProtectedRoute allowedRoles={['OWNER']}>
              <PartnerOnboardingPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/partner/shop"
          element={
            <ProtectedRoute allowedRoles={['OWNER']}>
              <OwnerShopPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/partner/staff"
          element={
            <ProtectedRoute allowedRoles={['OWNER']}>
              <OwnerStaffPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/partner/earnings"
          element={
            <ProtectedRoute allowedRoles={['OWNER']}>
              <OwnerEarningsPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/admin"
          element={
            <ProtectedRoute allowedRoles={['ADMIN']}>
              <AdminShopsPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/admin/shops/:shopId"
          element={
            <ProtectedRoute allowedRoles={['ADMIN']}>
              <AdminShopDetailPage />
            </ProtectedRoute>
          }
        />
        <Route path="*" element={<NotFoundPage />} />
      </Routes>
    </>
  );
}

export function App() {
  const [queryClient] = useState(createQueryClient);
  return (
    <MotionConfig reducedMotion="user">
      <QueryClientProvider client={queryClient}>
        <BrowserRouter>
          <AuthProvider>
            <AppRoutes />
          </AuthProvider>
        </BrowserRouter>
      </QueryClientProvider>
    </MotionConfig>
  );
}

export default App;
