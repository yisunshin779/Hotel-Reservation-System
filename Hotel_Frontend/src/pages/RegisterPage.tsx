import SelectField from '../components/controls/SelectField'
import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { AuthApi, RoleRequestsApi, USE_MOCK_AUTH } from '../api/hotel'
import { useAuth } from '../store/auth'
import AuthShell from '../components/AuthShell'
import type { Role } from '../types'
import RoleChoice, { AUTH_ROLES } from '../components/RoleChoice'
import { useQuery } from '@tanstack/react-query'

const LEVELS = ['Rất yếu', 'Yếu', 'Trung bình', 'Khá', 'Mạnh']

export default function RegisterPage() {
  const initialRole = (useLocation().state as { role?: Role } | null)?.role
  const [role, setRole] = useState<Role | ''>((AUTH_ROLES.some(r => r.value === initialRole) && initialRole) || '')
  const [branchId, setBranchId] = useState('')
  const [reason, setReason] = useState('')
  const internal = !!role && role !== 'guest'
  const needsBranch = internal && role !== 'admin'
  const branches = useQuery({ queryKey: ['registration-branches'], queryFn: RoleRequestsApi.branches, enabled: needsBranch && !USE_MOCK_AUTH })
  const [f, setF] = useState({ fullName: '', email: '', phone: '', password: '', confirm: '' })
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [loading, setLoading] = useState(false)
  const login = useAuth((s) => s.login)
  const navigate = useNavigate()

  const set = (k: keyof typeof f, v: string) => setF({ ...f, [k]: v })

  const phoneOk = /^0\d{9}$/.test(f.phone)
  const pwOk = f.password.length >= 8 && /[A-Za-z]/.test(f.password) && /\d/.test(f.password) && (USE_MOCK_AUTH || /^[A-Za-z\d]+$/.test(f.password))
  const matchOk = f.password === f.confirm
  const score = [
    f.password.length >= 8,
    /[a-z]/.test(f.password) && /[A-Z]/.test(f.password),
    /\d/.test(f.password),
    /[^A-Za-z0-9]/.test(f.password),
  ].filter(Boolean).length
  const canSubmit = role && f.fullName.trim() && f.email && phoneOk && pwOk && matchOk && (!internal || reason.trim()) && (!needsBranch || branchId)

  async function handleSubmit(e: FormEvent) {
    e.preventDefault()
    if (!canSubmit) return
    setError('')
    setLoading(true)
    try {
      const result = await AuthApi.register({
        fullName: f.fullName, email: f.email, phone: f.phone, password: f.password,
        role: role || undefined, branchId: needsBranch ? Number(branchId) : undefined, reason: internal ? reason : undefined,
      })
      if (result.token && result.user) {
        login(result.token, result.user)
        navigate('/search', { replace: true })
      } else {
        setNotice(result.message ?? 'Đăng ký thành công. Bạn có thể đăng nhập.')
      }
    } catch (err) {
      setError((err as Error).message)
    } finally {
      setLoading(false)
    }
  }

  return (
    <AuthShell
      slogan="Tạo tài khoản, đặt phòng nhanh hơn"
      sub="Chỉ mất một phút để đăng ký và nhận ưu đãi dành cho thành viên."
      perks={['Lưu thông tin cho lần đặt sau', 'Xem và hủy đơn dễ dàng', 'Nhận mã ưu đãi thành viên']}
    >
      {notice ? (
        <div className="auth-form">
          <h1>{internal ? 'Đã gửi yêu cầu' : 'Đăng ký thành công'}</h1>
          <p className="ok-msg">{notice}</p>
          <Link to="/login" className="btn primary">Đến trang đăng nhập</Link>
        </div>
      ) : (
      <form className="auth-form" onSubmit={handleSubmit}>
        <h1>Đăng ký</h1>

        <RoleChoice value={role} onChange={value => { setRole(value); setError('') }} disabled={loading} />
        {internal && <p className="auth-role-note">Admin sẽ xét duyệt thông tin công tác. Bạn chỉ được đăng nhập sau khi được cấp quyền.</p>}
        <fieldset disabled={!role || loading} style={{ border: 0, padding: 0, margin: 0, minWidth: 0, display: 'grid', gap: 14 }}>
        <label>
          Họ và tên
          <input autoComplete="name" required value={f.fullName} onChange={(e) => set('fullName', e.target.value)} />
        </label>
        <label>
          Email
          <input type="email" autoComplete="email" required value={f.email} onChange={(e) => set('email', e.target.value)} />
        </label>
        <label>
          Số điện thoại
          <input type="tel" autoComplete="tel" required value={f.phone} onChange={(e) => set('phone', e.target.value)} />
          {f.phone && !phoneOk && <small className="err">Gồm 10 số, bắt đầu bằng 0.</small>}
        </label>
        {needsBranch && <label>Chi nhánh công tác
          <SelectField value={branchId} onChange={e => setBranchId(e.target.value)} required>
            <option value="">Chọn chi nhánh</option>
            {(branches.data ?? []).map(b => <option key={b.id} value={b.id}>{b.name} — {b.city}</option>)}
          </SelectField>
          {branches.isLoading && <small>Đang tải chi nhánh (có thể mất khoảng một phút nếu máy chủ vừa khởi động lại)...</small>}
          {branches.error && <small className="err">{(branches.error as Error).message} <button type="button" className="btn" onClick={() => branches.refetch()}>Thử lại</button></small>}
        </label>}
        {internal && <label>Thông tin công tác và lý do yêu cầu vai trò
          <textarea required maxLength={500} rows={3} value={reason} onChange={e => setReason(e.target.value)} placeholder="Bộ phận, mã nhân viên (nếu có), nội dung đề nghị cấp quyền..." />
        </label>}
        <label>
          Mật khẩu
          <input type="password" autoComplete="new-password" required value={f.password} onChange={(e) => set('password', e.target.value)} />
          {f.password && (
            <>
              <div className="meter"><i className={`s${score}`} style={{ width: `${Math.max(1, score) * 25}%` }} /></div>
              <small className="hint">Độ mạnh: {LEVELS[score]}</small>
            </>
          )}
          {f.password && !pwOk && <small className="err">Ít nhất 8 ký tự gồm chữ Latin và số, không dấu cách hoặc ký tự đặc biệt.</small>}
        </label>
        <label>
          Nhập lại mật khẩu
          <input type="password" autoComplete="new-password" required value={f.confirm} onChange={(e) => set('confirm', e.target.value)} />
          {f.confirm && !matchOk && <small className="err">Mật khẩu nhập lại chưa khớp.</small>}
        </label>

        {error && <p className="err shake">{error}</p>}

        <button className="btn primary shine" disabled={loading || !canSubmit}>
          {loading ? 'Đang gửi...' : internal ? 'Gửi yêu cầu đăng ký' : 'Tạo tài khoản'}
        </button>
        {loading && !USE_MOCK_AUTH && <p className="mut" role="status">Đang kết nối máy chủ. Nếu máy chủ vừa khởi động lại, lần đầu có thể mất khoảng một phút.</p>}

        </fieldset>
        <div className="auth-links">
          <span className="mut">Đã có tài khoản?</span>
          <Link to="/login">Đăng nhập</Link>
        </div>
      </form>
      )}
    </AuthShell>
  )
}
