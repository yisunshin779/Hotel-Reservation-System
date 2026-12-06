import { lazy, Suspense } from 'react'
import LiveRoomsPage from './pages/LiveRoomsPage'
import LiveRoomDetailPage from './pages/LiveRoomDetailPage'
import LiveBookingPage from './pages/LiveBookingPage'
import { BACKEND_ENABLED } from './api/backend'
import LiveSearchPage from './pages/LiveSearchPage'
import LivePaymentPage from './pages/LivePaymentPage'
import LiveMyBookingsPage from './pages/LiveMyBookingsPage'
import GuestSupportPage from './pages/GuestSupportPage'
import LiveReportsPage from './pages/dashboard/LiveReportsPage'
import LiveHousekeepingPage from './pages/dashboard/LiveHousekeepingPage'
import { useAuth } from './store/auth'
import { Navigate, Route, Routes, useLocation } from 'react-router-dom'
import PublicLayout from './layouts/PublicLayout'
import DashboardLayout from './layouts/DashboardLayout'
import RequireRole from './components/RequireRole'
import HomePage from './pages/HomePage'
import AboutPage from './pages/AboutExperiencePage'
import BranchesPage from './pages/BranchesPage'
import RoomsPage from './pages/RoomsPage'
import RoomDetailPage from './pages/RoomDetailPage'
import SearchPage from './pages/SearchPage'
import GuestGuidePage from './pages/GuestGuidePage'
import AmenitiesPage from './pages/AmenitiesPage'
import AmenityDetailPage from './pages/AmenityDetailPage'
import AmenityBookingPage from './pages/AmenityBookingPage'
import MyAmenitiesPage from './pages/MyAmenitiesPage'
import LoginPage from './pages/LoginPage'
import RegisterPage from './pages/RegisterPage'
import ForgotPasswordPage from './pages/ForgotPasswordPage'
import ProfilePage from './pages/ProfilePage'
import BookingPage from './pages/BookingPage'
import PaymentPage from './pages/PaymentPage'
import MyBookingsPage from './pages/MyBookingsPage'
import RoomMapPage from './pages/dashboard/RoomMapPage'
import HousekeepingPage from './pages/dashboard/HousekeepingPage'
import ReservationsPage from './pages/dashboard/ReservationsPage'
import ReportsPage from './pages/dashboard/ReportsPage'
import PricingPage from './pages/dashboard/PricingPage'
import ReviewsPage from './pages/dashboard/ReviewsPage'
import OverviewPage from './pages/dashboard/OverviewPage'
import LiveOverviewPage from './pages/dashboard/LiveOverviewPage'
import AccountsPage from './pages/dashboard/AccountsPage'

const LiveReceptionPage = lazy(() => import('./pages/dashboard/LiveReceptionPage'))
const LiveSupportPage = lazy(() => import('./pages/dashboard/LiveSupportPage'))
const LiveRefundsPage = lazy(() => import('./pages/dashboard/LiveRefundsPage'))
const LiveWalkInPage = lazy(() => import('./pages/dashboard/LiveWalkInPage'))
const LiveCataloguePage = lazy(() => import('./pages/dashboard/LiveCataloguePage'))
const LiveMaintenancePage = lazy(() => import('./pages/dashboard/LiveMaintenancePage'))
const LivePricingPage = lazy(() => import('./pages/dashboard/LivePricingPage'))
const LiveBranchesPage = lazy(() => import('./pages/dashboard/LiveBranchesPage'))
const LiveServicesPage = lazy(() => import('./pages/dashboard/LiveServicesPage'))
const LiveAmenityRequestsPage = lazy(() => import('./pages/dashboard/LiveAmenityRequestsPage'))

export default function App() {
  const role = useAuth(s => s.user?.role)
  const staff = !!role && role !== 'guest'
  const location = useLocation()
  return (
    <Suspense fallback={<p role="status">Đang tải giao diện…</p>}><Routes>
      <Route element={<PublicLayout />}>
        <Route index element={staff ? <Navigate to="/about" replace /> : <HomePage />} />
        <Route path="about" element={<AboutPage />} />
        <Route path="branches" element={<BranchesPage />} />
        <Route path="rooms" element={BACKEND_ENABLED ? <LiveRoomsPage /> : <RoomsPage />} />
        <Route path="rooms/:id" element={BACKEND_ENABLED ? <LiveRoomDetailPage /> : <RoomDetailPage />} />
        <Route path="search" element={staff ? <Navigate to="/about" replace /> : BACKEND_ENABLED ? <LiveSearchPage /> : <SearchPage />} />
        <Route path="guide" element={staff ? <Navigate to="/about" replace /> : <GuestGuidePage />} />
        <Route path="amenities" element={<AmenitiesPage />} />
        <Route path="amenities/:id" element={<AmenityDetailPage />} />
        <Route path="login" element={<LoginPage />} />
        <Route path="register" element={<RegisterPage />} />
        <Route path="forgot-password" element={<ForgotPasswordPage />} />
        <Route path="reset-password" element={<ForgotPasswordPage />} />

        <Route element={<RequireRole roles={['guest', 'receptionist', 'manager', 'admin', 'housekeeping']} />}>
          <Route path="profile" element={<ProfilePage />} />
        </Route>

        <Route element={<RequireRole roles={['guest']} />}>
          <Route path="book" element={BACKEND_ENABLED ? <LiveBookingPage /> : <BookingPage />} />
          <Route path="pay/:id" element={BACKEND_ENABLED ? <LivePaymentPage /> : <PaymentPage />} />
          <Route path="my-bookings" element={BACKEND_ENABLED ? (location.search === '?status=CHECKED_OUT' ? <Navigate to="/feedback" replace /> : <LiveMyBookingsPage key={location.search} />) : <MyBookingsPage />} />
          <Route path="support" element={BACKEND_ENABLED ? <GuestSupportPage /> : <Navigate to="/branches" replace />} />
          <Route path="feedback" element={BACKEND_ENABLED ? <LiveMyBookingsPage key="feedback" feedbackOnly /> : <Navigate to="/my-bookings" replace />} />
          <Route path="amenities/:id/book" element={<AmenityBookingPage />} />
          <Route path="my-amenities" element={<MyAmenitiesPage />} />
        </Route>
      </Route>

      <Route element={<RequireRole roles={['receptionist', 'manager', 'admin', 'housekeeping']} />}>
        <Route path="dashboard" element={<DashboardLayout />}>
          <Route index element={BACKEND_ENABLED ? (role === 'housekeeping' ? <LiveHousekeepingPage /> : role === 'receptionist' ? <LiveReceptionPage /> : <LiveOverviewPage />) : <OverviewPage />} />
          <Route element={<RequireRole roles={BACKEND_ENABLED ? ['manager', 'admin'] : ['manager', 'admin', 'receptionist']} />}>
            <Route path="rooms" element={BACKEND_ENABLED ? <LiveCataloguePage /> : <RoomMapPage />} />
            <Route path="reports" element={BACKEND_ENABLED ? <LiveReportsPage /> : <ReportsPage />} />
            <Route path="reviews" element={<ReviewsPage />} />
          </Route>
          <Route element={<RequireRole roles={BACKEND_ENABLED ? ['housekeeping', 'receptionist'] : ['housekeeping', 'receptionist', 'admin', 'manager']} />}>
            <Route path="housekeeping" element={BACKEND_ENABLED ? <LiveHousekeepingPage /> : <HousekeepingPage />} />
          </Route>
          <Route element={<RequireRole roles={BACKEND_ENABLED ? ['receptionist', 'admin'] : ['receptionist', 'admin', 'manager']} />}>
            <Route path="reservations" element={BACKEND_ENABLED ? <LiveReceptionPage /> : <ReservationsPage />} />
            <Route path="maintenance" element={<LiveMaintenancePage />} />
          </Route>
          <Route element={<RequireRole roles={['receptionist', 'manager', 'admin']} />}>
            <Route path="refunds" element={<LiveRefundsPage />} />
          </Route>
          <Route element={<RequireRole roles={['receptionist', 'admin']} />}>
            <Route path="amenity-requests" element={<LiveAmenityRequestsPage />} />
          </Route>
          <Route element={<RequireRole roles={['receptionist']} />}>
            <Route path="support" element={<LiveSupportPage />} />
            <Route path="walk-in" element={<LiveWalkInPage />} />
          </Route>
          <Route element={<RequireRole roles={BACKEND_ENABLED ? ['admin'] : ['admin', 'manager']} />}>
            <Route path="pricing" element={BACKEND_ENABLED ? <LivePricingPage /> : <PricingPage />} />
          </Route>
          <Route element={<RequireRole roles={['admin']} />}>
            <Route path="branches" element={<LiveBranchesPage />} />
            <Route path="services" element={<LiveServicesPage />} />
            <Route path="accounts" element={<AccountsPage />} />
          </Route>
        </Route>
      </Route>

      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes></Suspense>
  )
}
