import LiveBookingPage from './pages/LiveBookingPage'
import { BACKEND_ENABLED } from './api/backend'
import LiveSearchPage from './pages/LiveSearchPage'
import LivePaymentPage from './pages/LivePaymentPage'
import LiveMyBookingsPage from './pages/LiveMyBookingsPage'
import LiveReportsPage from './pages/dashboard/LiveReportsPage'
import LiveHousekeepingPage from './pages/dashboard/LiveHousekeepingPage'
import LiveStayPage from './pages/dashboard/LiveStayPage'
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
import AccountsPage from './pages/dashboard/AccountsPage'

export default function App() {
  const role = useAuth(s => s.user?.role)
  const location = useLocation()
  return (
    <Routes>
      <Route element={<PublicLayout />}>
        <Route index element={<HomePage />} />
        <Route path="about" element={<AboutPage />} />
        <Route path="branches" element={<BranchesPage />} />
        <Route path="rooms" element={<RoomsPage />} />
        <Route path="rooms/:id" element={<RoomDetailPage />} />
        <Route path="search" element={BACKEND_ENABLED ? <LiveSearchPage /> : <SearchPage />} />
        <Route path="guide" element={<GuestGuidePage />} />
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
          <Route path="feedback" element={BACKEND_ENABLED ? <LiveMyBookingsPage key="feedback" feedbackOnly /> : <Navigate to="/my-bookings" replace />} />
          <Route path="amenities/:id/book" element={<AmenityBookingPage />} />
          <Route path="my-amenities" element={<MyAmenitiesPage />} />
        </Route>
      </Route>

      <Route element={<RequireRole roles={['receptionist', 'manager', 'admin', 'housekeeping']} />}>
        <Route path="dashboard" element={<DashboardLayout />}>
          <Route index element={BACKEND_ENABLED ? (role === 'housekeeping' ? <LiveHousekeepingPage /> : role === 'receptionist' ? <LiveStayPage /> : <LiveReportsPage />) : <OverviewPage />} />
          <Route path="rooms" element={BACKEND_ENABLED ? <div className="card">Chức năng này chưa sẵn sàng. Vui lòng liên hệ khách sạn để được hỗ trợ.</div> : <RoomMapPage />} />
          <Route path="housekeeping" element={BACKEND_ENABLED ? <LiveHousekeepingPage /> : <HousekeepingPage />} />
          <Route path="reservations" element={BACKEND_ENABLED ? <LiveStayPage /> : <ReservationsPage />} />

          <Route element={<RequireRole roles={['manager', 'admin']} />}>
            <Route path="reports" element={BACKEND_ENABLED ? <LiveReportsPage /> : <ReportsPage />} />
            <Route path="pricing" element={BACKEND_ENABLED ? <div className="card">Chức năng này chưa sẵn sàng. Vui lòng liên hệ khách sạn để được hỗ trợ.</div> : <PricingPage />} />
            <Route path="reviews" element={<ReviewsPage />} />
          </Route>
          <Route element={<RequireRole roles={['admin']} />}>
            <Route path="accounts" element={<AccountsPage />} />
          </Route>
        </Route>
      </Route>

      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}
