import { useState } from 'react'
import { NavLink } from 'react-router-dom'
export const ROOM_STATUS: Record<string, string> = { PENDING_PAYMENT: 'Chờ thanh toán', CONFIRMED: 'Đã xác nhận', CHECKED_IN: 'Đang lưu trú', CHECKED_OUT: 'Đã trả phòng', CANCELLED: 'Đã hủy', EXPIRED: 'Hết hạn giữ phòng', NO_SHOW: 'Không đến' }
export const PAYMENT_STATUS: Record<string, string> = { PAID: 'Đã thanh toán', PARTIAL: 'Đã thanh toán một phần', PENDING: 'Chờ thanh toán', UNPAID: 'Chưa thanh toán', REFUNDED: 'Đã hoàn tiền', NOT_DUE: 'Không còn yêu cầu thanh toán', NOT_REQUESTED: 'Chưa phát sinh thanh toán' }
export const SERVICE_STATUS: Record<string, string> = { PENDING: 'Chờ xác nhận', CONFIRMED: 'Đã xác nhận', COMPLETED: 'Đã hoàn thành', CANCELLED: 'Đã hủy', REJECTED: 'Đã từ chối' }
export function HistoryNav() {
  return <nav className="history-switch" aria-label="Lịch sử đặt chỗ"><NavLink to="/my-bookings">Đơn đặt phòng</NavLink><NavLink to="/my-amenities">Lịch dịch vụ</NavLink></nav>
}
export function HistoryCode({ code }: { code: string }) {
  const [copied, setCopied] = useState(false)
  const [error, setError] = useState(false)
  return <div className="history-code"><span>Mã đơn</span><b>{code}</b><button type="button" aria-label={'Sao chép mã đơn ' + code} onClick={async () => {
    try { await navigator.clipboard.writeText(code); setCopied(true); setError(false) } catch { setError(true) }
  }}>{copied ? 'Đã sao chép' : 'Sao chép'}</button>{error && <small role="status">Hãy chọn mã đơn để sao chép.</small>}</div>
}
export function HistoryPager({ page, size, total, busy, onPage }: { page: number; size: number; total: number; busy: boolean; onPage: (page: number) => void }) {
  if (total <= size) return null
  return <div className="history-pagination"><button className="btn" disabled={busy || page === 0} onClick={() => onPage(page - 1)}>Trang trước</button><span>Trang {page + 1} / {Math.max(1, Math.ceil(total / size))}</span><button className="btn" disabled={busy || (page + 1) * size >= total} onClick={() => onPage(page + 1)}>Trang sau</button></div>
}
export const historyDate = (date: string) => new Date(date.length === 10 ? date + 'T00:00:00' : date).toLocaleDateString('vi-VN')
