import { BACKEND_ENABLED } from '../api/backend'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../store/auth'
import Dropdown from '../components/Dropdown'
import LangSwitch from '../components/LangSwitch'
import TopProgress from '../components/TopProgress'
import BrandLogo from '../components/BrandLogo'
import NotificationsBell from '../components/NotificationsBell'

export default function PublicLayout() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const staff = !!user && user.role !== 'guest'

  return (
    <>
      <TopProgress />
      <header className="top">
        <Link
          to={staff ? '/about' : '/'}
          className="logo"
          onClick={() => {
            if (pathname === '/') window.scrollTo({ top: 0, behavior: 'smooth' })
          }}
        >
          <BrandLogo />
        </Link>

        <nav>
          <Dropdown label="Khám phá">
            <Link to="/about"><b>Về Sứ Hotel</b><small>Câu chuyện và giá trị</small></Link>
            <Link to="/branches"><b>Chi nhánh</b><small>Hà Nội, Đà Nẵng, TP.HCM</small></Link>
            <Link to="/rooms"><b>{staff ? 'Hạng phòng & đánh giá' : 'Hạng phòng'}</b><small>Standard, Deluxe, Suite</small></Link>
            <Link to="/amenities"><b>Dịch vụ tiện ích</b><small>Bể bơi, nhà hàng, bar, thể thao</small></Link>
          </Dropdown>
          {!staff && <NavLink to="/search">Tìm phòng</NavLink>}
          {!staff && <Dropdown label="Chuyến đi của bạn">
            <Link to="/guide"><b>Hướng dẫn & trợ giúp</b><small>Đặt phòng, thanh toán, lưu trú</small></Link>
            <Link to="/my-bookings"><b>Đơn của tôi</b><small>Quản lý đặt phòng và lịch dịch vụ</small></Link>
            {BACKEND_ENABLED && <Link to="/support"><b>Yêu cầu hỗ trợ</b><small>Gửi yêu cầu và xem phản hồi từ lễ tân</small></Link>}
            <Link to="/feedback"><b>Đánh giá kỳ nghỉ</b><small>Chấm sao và gửi nhận xét sau lưu trú</small></Link>
            <Link to="/branches"><b>Liên hệ chi nhánh</b><small>Địa chỉ và số điện thoại</small></Link>
          </Dropdown>}
          {staff && <NavLink to="/dashboard">Trang làm việc</NavLink>}
        </nav>

        {user && !BACKEND_ENABLED && <NotificationsBell />}
        {user ? (
          <Dropdown
            align="right"
            label={
              <>
                <span className="avatar-sm">{user.fullName.trim().charAt(0).toUpperCase()}</span>
                <span className="uname">{user.fullName}</span>
              </>
            }
          >
            <div className="dd-head"><b>{user.fullName}</b><small>{user.email}</small></div>
            <div className="dd-sep" />
            <Link to="/profile">Hồ sơ cá nhân</Link>
            {user.role === 'guest' && <Link to="/my-bookings">Đơn của tôi</Link>}
            {staff && <Link to="/dashboard">Trang quản lý</Link>}
            <div className="dd-sep" />
            <button type="button" onClick={() => { logout(); navigate('/') }}>Đăng xuất</button>
          </Dropdown>
        ) : (
          <>
            <Link to="/login" className="btn">Đăng nhập</Link>
            <Link to="/register" className="btn primary">Đăng ký</Link>
          </>
        )}
      </header>

      <main className="page"><Outlet /></main>

      <footer className="site-foot">
        <div className="foot-in">
          <div>
            <div className="logo"><BrandLogo tagline="HOSPITALITY · VIETNAM" /></div>
            <p>Hệ thống khách sạn ba chi nhánh, đặt phòng nhanh chóng và giá rõ ràng.</p>
          </div>
          <div>
            <h4>Khám phá</h4>
            <Link to="/about">Về Sứ Hotel</Link>
            <Link to="/branches">Chi nhánh</Link>
            <Link to="/rooms">Hạng phòng & đánh giá</Link>
            <Link to="/amenities">Dịch vụ tiện ích</Link>
            {!staff && <Link to="/guide">Hướng dẫn & trợ giúp</Link>}
          </div>
          {!staff && <div>
            <h4>Đặt phòng</h4>
            <Link to="/search">Tìm phòng</Link>
            <Link to="/login">Đăng nhập</Link>
            <Link to="/register">Đăng ký</Link>
          </div>}
          <div>
            <h4>Ngôn ngữ</h4>
            <LangSwitch />
          </div>
        </div>
        <div className="foot-copy">© 2026 Sứ Hotel · Đồ án Phân tích thiết kế hệ thống</div>
      </footer>
    </>
  )
}
