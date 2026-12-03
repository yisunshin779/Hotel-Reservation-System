import type { Role } from '../types'
import './RoleChoice.css'

export const AUTH_ROLES: { value: Role; label: string; hint: string }[] = [
  { value: 'guest', label: 'Khách hàng', hint: 'Đặt phòng và dịch vụ' },
  { value: 'receptionist', label: 'Lễ tân', hint: 'Tiếp đón và quản lý lưu trú' },
  { value: 'manager', label: 'Quản lý', hint: 'Theo dõi hoạt động chi nhánh' },
  { value: 'housekeeping', label: 'Dọn phòng', hint: 'Nhận công việc buồng phòng' },
  { value: 'admin', label: 'Admin', hint: 'Quản trị toàn hệ thống' },
]
export const roleLabel = (role: string) => AUTH_ROLES.find(r => r.value === role.toLowerCase())?.label ?? role
export const backendRole = (role: Role) => role === 'guest' ? 'GUEST' : role.toUpperCase()
export default function RoleChoice({ value, onChange, disabled = false }: {
  value: Role | ''; onChange: (role: Role) => void; disabled?: boolean
}) {
  return <fieldset className="auth-role-choice" disabled={disabled}>
    <legend>Bạn muốn sử dụng vai trò nào?</legend>
    <div>{AUTH_ROLES.map(role => <label key={role.value} className={value === role.value ? 'selected' : ''}>
      <input type="radio" name="auth-role" value={role.value} checked={value === role.value}
        onChange={() => onChange(role.value)} required />
      <span><b>{role.label}</b><small>{role.hint}</small></span>
    </label>)}</div>
  </fieldset>
}
