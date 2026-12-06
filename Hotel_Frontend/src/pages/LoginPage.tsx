import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { AuthApi, USE_MOCK_AUTH } from '../api/hotel'
import { useAuth } from '../store/auth'
import type { Role } from '../types'
import RoleChoice from '../components/RoleChoice'
import BrandLogo from '../components/BrandLogo'

const MOCK_DEMOS = [
  { label: 'Khách', email: 'khach@example.com' },
  { label: 'Lễ tân', email: 'letan@example.com' },
  { label: 'Quản trị', email: 'admin@example.com' },
]

const LIVE_DEMOS = [
  { label: 'Khách hàng', email: 'khach@example.com' },
  { label: 'Lễ tân', email: 'letan@example.com' },
  { label: 'Admin', email: 'admin@example.com' },
  { label: 'Quản lý', email: 'manager@example.com' },
  { label: 'Dọn phòng', email: 'housekeeping@example.com' },
]
const SHOW_LOCAL_DEMOS = import.meta.env.VITE_SHOW_DEMO_ACCOUNTS === 'true'
  && ['localhost', '127.0.0.1', '[::1]'].includes(window.location.hostname)
const DEMOS = USE_MOCK_AUTH ? MOCK_DEMOS : LIVE_DEMOS
export default function LoginPage() {
  const { t } = useTranslation()
  const [role, setRole] = useState<Role | ''>('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [showPw, setShowPw] = useState(false)
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)

  const login = useAuth((s) => s.login)
  const navigate = useNavigate()
  const loginState = useLocation().state as { from?: string; passwordChanged?: boolean } | null
  const from = loginState?.from
  useEffect(() => {
    if (loginState?.passwordChanged) useAuth.getState().logout()
  }, [loginState?.passwordChanged])

  async function handleSubmit(e: FormEvent) {
    e.preventDefault()
    setError('')
    if (!role) { setError('Vui lòng chọn vai trò đăng nhập.'); return }
    setLoading(true)
    try {
      const { token, user } = await AuthApi.login(email, password, role)
      login(token, user)
      navigate(user.role === 'guest' ? (from && !from.startsWith('/dashboard') ? from : '/') : '/dashboard', { replace: true })
    } catch (err) {
      setError((err as Error).message)
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="auth-page">
      <div className="bg-photo" />
      <div className="bg-shade" />
      {Array.from({ length: 14 }).map((_, i) => (
        <span
          key={i}
          className="spark"
          style={{
            left: `${(i * 7 + 5) % 100}%`,
            animationDelay: `${(i * 0.9) % 8}s`,
            animationDuration: `${9 + (i % 5) * 2}s`,
          }}
        />
      ))}

      <div className="auth">
        <section className="auth-hero">
          <span className="orb o1" />
          <span className="orb o2" />
          <span className="orb o3" />
          <div className="hero-content">
            <BrandLogo className="auth-brand" tagline="HOSPITALITY · VIETNAM" />
            <h2>{t('Nghỉ ngơi trọn vẹn, đặt phòng dễ dàng')}</h2>
            <p>{t('Đăng nhập để quản lý đặt phòng và nhận ưu đãi dành riêng cho bạn.')}</p>
            <ul className="perks">
              <li style={{ animationDelay: '0.5s' }}>✓ {t('Phòng trống cập nhật theo thời gian thực')}</li>
              <li style={{ animationDelay: '0.7s' }}>✓ {t('Hủy miễn phí trước 48 giờ')}</li>
              <li style={{ animationDelay: '0.9s' }}>✓ {t('Mã ưu đãi cho thành viên')}</li>
            </ul>
          </div>
        </section>

        <form className="auth-form" onSubmit={handleSubmit}>
          <h1>{t('Đăng nhập')}</h1>
          {loginState?.passwordChanged && <p className="ok-msg" role="status">Đã đổi mật khẩu. Vui lòng đăng nhập bằng mật khẩu mới.</p>}

          <RoleChoice value={role} onChange={value => { setRole(value); setError('') }} disabled={loading} />
          <p className="auth-role-note">{role ? 'Nhập email và mật khẩu của tài khoản đã được cấp vai trò này.' : 'Chọn vai trò, sau đó nhập thông tin đăng nhập của bạn.'}</p>
          <fieldset disabled={!role || loading} style={{ border: 0, padding: 0, margin: 0, minWidth: 0, display: 'grid', gap: 14 }}>
          <label>
            Email
            <input type="email" autoComplete="username" required value={email} onChange={(e) => setEmail(e.target.value)} />
          </label>

          <label>
            {t('Mật khẩu')}
            <div className="pw">
              <input
                type={showPw ? 'text' : 'password'}
                required
                autoComplete="current-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
              <button type="button" className="pw-toggle" onClick={() => setShowPw(!showPw)}>
                {showPw ? t('Ẩn') : t('Hiện')}
              </button>
            </div>
          </label>

          {error && <p className="err shake">{t(error)}</p>}

          <button className="btn primary shine" disabled={loading || !role}>
            {loading ? t('Đang xử lý...') : t('Đăng nhập')}
          </button>
          {loading && !USE_MOCK_AUTH && <p className="mut" role="status">Đang kết nối máy chủ. Nếu máy chủ vừa khởi động lại, lần đầu có thể mất khoảng một phút.</p>}
          </fieldset>

          <div className="auth-links">
            <Link to="/forgot-password">{t('Quên mật khẩu?')}</Link>
            <Link to="/register" state={{ role }}>{t('Tạo tài khoản')}</Link>
          </div>

          {(USE_MOCK_AUTH || SHOW_LOCAL_DEMOS) && <div className="demo">
            <span className="mut">{t(USE_MOCK_AUTH ? 'Dùng tài khoản demo:' : 'Demo local — chọn vai trò để điền tài khoản:')}</span>
            <div>
              {DEMOS.map((d) => (
                <button
                  type="button"
                  key={d.email}
                  className="chip"
                  onClick={() => { setRole(d.email.startsWith('khach') ? 'guest' : d.email.startsWith('letan') ? 'receptionist' : d.email.startsWith('manager') ? 'manager' : d.email.startsWith('housekeeping') ? 'housekeeping' : 'admin'); setEmail(d.email); setPassword(USE_MOCK_AUTH ? '12345678' : import.meta.env.VITE_LOCAL_DEMO_PASSWORD || 'DemoHotel123'); setError('') }}
                >
                  {t(d.label)}
                </button>
              ))}
            </div>
          </div>}
        </form>
      </div>
    </div>
  )
}
