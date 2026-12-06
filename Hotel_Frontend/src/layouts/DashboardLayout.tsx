import { BACKEND_ENABLED } from '../api/backend'
import '../components/AdminRecords.css'
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../store/auth'
import { RoleRequestsApi } from '../api/hotel'
import PageTransition from '../components/PageTransition'
import TopProgress from '../components/TopProgress'
import BrandLogo from '../components/BrandLogo'
import NotificationsBell from '../components/NotificationsBell'

const ROLE_LABEL: Record<string, string> = {
  receptionist: 'Lễ tân',
  manager: 'Quản lý',
  admin: 'Quản trị viên',
  guest: 'Khách hàng',
  housekeeping: 'Dọn phòng',
}

interface NavItem { to: string; label: string; end?: boolean; roles?: string[] }
const GROUPS: { title: string; adminOnly: boolean; items: NavItem[] }[] = [
  {
    title: 'Vận hành khách sạn', adminOnly: false,
    items: [
      { to: '/dashboard', label: 'Tổng quan', end: true },
      { to: '/dashboard/rooms', label: BACKEND_ENABLED ? 'Phòng & hạng phòng' : 'Sơ đồ phòng', roles: ['manager', 'admin'] },
      { to: '/dashboard/housekeeping', label: 'Dọn phòng', roles: ['receptionist', 'housekeeping'] },
      { to: '/dashboard/reservations', label: 'Đơn đặt phòng', roles: ['receptionist', 'admin'] },
      ...(BACKEND_ENABLED ? [{ to: '/dashboard/amenity-requests', label: 'Đơn đặt tiện ích', roles: ['receptionist', 'admin'] }] : []),
      ...(BACKEND_ENABLED ? [
        { to: '/dashboard/walk-in', label: 'Đặt phòng tại quầy', roles: ['receptionist'] },
        { to: '/dashboard/support', label: 'Yêu cầu hỗ trợ', roles: ['receptionist'] },
        { to: '/dashboard/maintenance', label: 'Bảo trì phòng', roles: ['receptionist', 'admin'] },
        { to: '/dashboard/refunds', label: 'Hoàn tiền mặt', roles: ['receptionist', 'manager', 'admin'] },
      ] : []),
    ],
  },
  {
    title: 'Quản trị', adminOnly: true,
    items: [
      { to: '/dashboard/reports', label: 'Báo cáo' },
      { to: '/dashboard/pricing', label: 'Giá & khuyến mãi', roles: ['admin'] },
      ...(BACKEND_ENABLED ? [
        { to: '/dashboard/branches', label: 'Chi nhánh', roles: ['admin'] },
        { to: '/dashboard/services', label: 'Dịch vụ tính phí', roles: ['admin'] },
      ] : []),
      { to: '/dashboard/reviews', label: 'Đánh giá' },
    ],
  },
]

const TITLES: Record<string, string> = {
  '/dashboard': 'Tổng quan',
  '/dashboard/rooms': 'Phòng & hạng phòng',
  '/dashboard/walk-in': 'Đặt phòng tại quầy',
  '/dashboard/support': 'Yêu cầu hỗ trợ',
  '/dashboard/maintenance': 'Bảo trì phòng',
  '/dashboard/refunds': 'Hoàn tiền mặt',
  '/dashboard/branches': 'Chi nhánh',
  '/dashboard/services': 'Dịch vụ tính phí',
  '/dashboard/housekeeping': 'Công việc dọn phòng',
  '/dashboard/reservations': 'Đơn đặt phòng',
  '/dashboard/amenity-requests': 'Đơn đặt tiện ích',
  '/dashboard/reports': 'Báo cáo',
  '/dashboard/pricing': 'Giá & khuyến mãi',
  '/dashboard/reviews': 'Đánh giá',
  '/dashboard/accounts': 'Quản lý tài khoản',
}

export default function DashboardLayout() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const [open, setOpen] = useState(false)
  const canManage = user?.role === 'manager' || user?.role === 'admin'
  const showBranch = BACKEND_ENABLED && !!user?.branchId && (user.role === 'receptionist' || user.role === 'housekeeping')
  const branchOptions = useQuery({ queryKey: ['registration-branches'], queryFn: RoleRequestsApi.branches, enabled: showBranch })
  const branchName = branchOptions.data?.find(branch => String(branch.id) === user?.branchId)?.name

  return (
    <div className="dsh">
    <TopProgress />
      <div className={`dsh-scrim ${open ? 'show' : ''}`} onClick={() => setOpen(false)} />

      <aside className={`dsh-side ${open ? 'open' : ''}`}>
        <Link to="/dashboard" className="dsh-brand">
          <BrandLogo />
          <small>Quản lý</small>
        </Link>

        {GROUPS.filter((g) => !g.adminOnly || canManage).map((g) => (
          <div key={g.title}>
            <div className="dsh-group">{g.title}</div>
            <nav>
              {g.items.filter(i => (!BACKEND_ENABLED || !i.roles || i.roles.includes(user?.role || '')) && (user?.role !== 'housekeeping' || i.to === '/dashboard' || i.to === '/dashboard/housekeeping')).map((i) => (
                <NavLink key={i.to} to={i.to} end={i.end} onClick={() => setOpen(false)}>{i.label}</NavLink>
              ))}
            </nav>
          </div>
        ))}
        {user?.role === 'admin' && <div>
          <div className="dsh-group">Hệ thống</div>
          <nav><NavLink to="/dashboard/accounts" onClick={() => setOpen(false)}>Tài khoản</NavLink></nav>
        </div>}

        <div className="dsh-spacer" />

        <div className="dsh-user">
          <div className="dsh-user-row">
            <span className="dsh-avatar">{user?.fullName.trim().charAt(0).toUpperCase()}</span>
            <div>
              <b>{user?.fullName}</b>
              <small>{ROLE_LABEL[user?.role ?? 'guest']}</small>
            </div>
          </div>
          <Link to="/profile" className="btn" onClick={() => setOpen(false)}>Hồ sơ cá nhân</Link>
          <button className="btn" onClick={() => { logout(); navigate('/login') }}>Đăng xuất</button>
        </div>
      </aside>

      <div className="dsh-body">
        <header className="dsh-top">
          <button className="dsh-burger" onClick={() => setOpen(true)} aria-label="Mở menu">☰</button>
          <span className="dsh-crumb">{TITLES[pathname] ?? 'Quản lý'}</span>
          {!BACKEND_ENABLED && <NotificationsBell />}
          <Link to="/about" className="btn">← Website Sứ Hotel</Link>
        </header>
        {showBranch && <div className="dsh-branch-banner" role="status"><span>Chi nhánh đang làm việc</span><strong>{branchName ?? (branchOptions.isPending ? 'Đang tải tên chi nhánh…' : `Chi nhánh #${user?.branchId}`)}</strong></div>}
        <main className="dsh-main"><PageTransition /></main>
      </div>
    </div>
  )
}
