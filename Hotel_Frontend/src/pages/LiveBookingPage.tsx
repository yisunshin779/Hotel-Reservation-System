import { useState } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom'
import { useMutation } from '@tanstack/react-query'
import { LiveApi } from '../api/backend'
import { ApiError } from '../api/client'
import type { BookingRequest, LiveRoom, SearchCriteria } from '../api/backend'
import { useAuth } from '../store/auth'
import SelectField from '../components/controls/SelectField'
import { vnd } from '../lib'

export default function LiveBookingPage() {
  const state = useLocation().state as { room: LiveRoom; criteria: SearchCriteria } | null
  const user = useAuth(s => s.user)!
  const navigate = useNavigate()
  const [contact, setContact] = useState({ fullName: user.fullName, email: user.email, phone: user.phone ?? '' })
  const [note, setNote] = useState('')
  const [promotion, setPromotion] = useState('')
  const [mode, setMode] = useState<'FULL' | 'DEPOSIT' | 'PAY_AT_HOTEL'>('FULL')
  const preview = useMutation({ mutationFn: LiveApi.previewBooking })
  const confirm = useMutation({
    mutationFn: async (request: BookingRequest) => {
      if (!preview.data) throw new Error('Vui lòng xem lại báo giá.')
      const storage = 'su-hotel-booking-v2:' + user.id + ':' + JSON.stringify(request)
      const saved = sessionStorage.getItem(storage)
      const attempt: { key: string; quoteToken: string } = saved
        ? JSON.parse(saved) : { key: crypto.randomUUID(), quoteToken: preview.data.quoteToken }
      sessionStorage.setItem(storage, JSON.stringify(attempt))
      try {
        const receipt = await LiveApi.confirmBooking(request, attempt.quoteToken, attempt.key)
        sessionStorage.removeItem(storage)
        return receipt
      } catch (error) {
        // A timeout can happen after the server committed: retry the exact key AND quote.
        if (error instanceof ApiError && error.status && error.status >= 400 && error.status < 500
          && error.code !== 'BOOKING_REQUEST_CONFLICT') {
          sessionStorage.removeItem(storage)
          preview.reset()
        }
        throw error
      }
    },
    onSuccess: (receipt, request) => navigate('/pay/' + encodeURIComponent(receipt.code), { replace: true, state: { plan: request.paymentMode === 'DEPOSIT' ? 'DEPOSIT' : 'FULL' } }),
  })
  if (!state) return <Navigate to="/search" replace />
  const { room, criteria } = state
  const request: BookingRequest = {
    draft: { branchId: room.branchId, checkIn: criteria.ngayNhan, checkOut: criteria.ngayTra,
      guestCount: criteria.soNguoiLon + criteria.soTreEm,
      items: [{ roomTypeId: Number(room.id.slice('hotel:'.length)), quantity: criteria.soLuongPhong }] },
    guest: { fullName: contact.fullName.trim(), email: contact.email.trim(), phone: contact.phone.trim() },
    specialRequests: note.trim(), promotionCode: promotion.trim() || null, paymentMode: mode,
  }
  const quoted = !!preview.data && JSON.stringify(preview.variables) === JSON.stringify(request)
  const busy = preview.isPending || confirm.isPending
  return <form className="card" style={{ maxWidth: 680, margin: '24px auto' }} onSubmit={event => {
    event.preventDefault()
    if (busy) return
    confirm.reset()
    if (quoted) confirm.mutate(request)
    else preview.mutate(request)
  }}>
    <Link to="/search" className="mut">← Chọn phòng khác</Link>
    <h1>Xác nhận đặt phòng</h1>
    <p><b>{room.branchName} · {room.tenLoaiPhong}</b><br />{criteria.ngayNhan} → {criteria.ngayTra} · {criteria.soLuongPhong} phòng</p>
    <fieldset disabled={busy} style={{ border: 0, padding: 0, margin: 0 }}>
      <label>Họ tên người ở<input required maxLength={160} autoComplete="name" value={contact.fullName} onChange={e => setContact({ ...contact, fullName: e.target.value })} /></label>
      <label>Email liên hệ<input required type="email" maxLength={254} autoComplete="email" value={contact.email} onChange={e => setContact({ ...contact, email: e.target.value })} /></label>
      <label>Số điện thoại<input required type="tel" maxLength={25} autoComplete="tel" value={contact.phone} onChange={e => setContact({ ...contact, phone: e.target.value })} /></label>
      <label>Thanh toán<SelectField value={mode} onChange={e => setMode(e.target.value as typeof mode)}>
        <option value="FULL">Thanh toán toàn bộ</option><option value="DEPOSIT">Đặt cọc 30%</option><option value="PAY_AT_HOTEL">Trả tại khách sạn</option>
      </SelectField></label>
      <label>Mã ưu đãi (nếu có)<input maxLength={40} value={promotion} onChange={e => setPromotion(e.target.value.toUpperCase())} /></label>
      <label>Yêu cầu đặc biệt<textarea rows={3} maxLength={1000} value={note} onChange={e => setNote(e.target.value)} /></label>
    </fieldset>
    {quoted && preview.data && <div className="card" style={{ background: 'var(--bg)' }}>
      <p>Giá phòng: {vnd(preview.data.subtotal)}</p>
      {preview.data.promotion.discount > 0 && <p>Ưu đãi: −{vnd(preview.data.promotion.discount)}</p>}
      <p className="price">Tổng thanh toán: {vnd(preview.data.total)}</p>
      <p>{mode === 'PAY_AT_HOTEL' ? 'Đặt phòng được xác nhận để thanh toán tại khách sạn.' : 'Thanh toán bước tiếp theo: ' + vnd(preview.data.plannedAmount)}</p>
      <small>Giá và phòng trống sẽ được kiểm tra lại khi xác nhận.</small>
    </div>}
    {(preview.error || confirm.error) && <p className="err" role="alert">{(preview.error ?? confirm.error)?.message}</p>}
    <button className="btn primary" disabled={busy}>{busy ? 'Đang xử lý...' : quoted ? 'Xác nhận đặt phòng' : 'Kiểm tra giá và ưu đãi'}</button>
  </form>
}
