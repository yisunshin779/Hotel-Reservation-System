import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { LiveApi } from '../api/backend'
import type { PaymentSummary } from '../api/backend'
import { useAuth } from '../store/auth'
import { vnd } from '../lib'

const STATUS: Record<string, string> = { PENDING_PAYMENT: 'Chờ thanh toán', CONFIRMED: 'Đã xác nhận', CANCELLED: 'Đã hủy', EXPIRED: 'Hết hạn', CHECKED_IN: 'Đã nhận phòng', CHECKED_OUT: 'Đã trả phòng', NO_SHOW: 'Không đến' }
export function BookingLookup() {
  const [code, setCode] = useState('')
  const navigate = useNavigate()
  return <form className="card narrow" onSubmit={e => { e.preventDefault(); if (code.trim()) navigate('/pay/' + encodeURIComponent(code.trim())) }}>
    <h1>Tra cứu đơn đặt phòng</h1><p>Nhập mã nhận được sau khi giữ phòng để xem trạng thái và thanh toán.</p>
    <label>Mã đơn<input required value={code} onChange={e => setCode(e.target.value)} /></label>
    <button className="btn primary" disabled={!code.trim()}>Tra cứu</button>
  </form>
}
export default function LivePaymentPage() {
  const { id = '' } = useParams()
  const user = useAuth(s => s.user)
  const client = useQueryClient()
  const key = ['live-payment', user?.id, id]
  const q = useQuery({ queryKey: key, queryFn: () => LiveApi.payment(id), refetchInterval: 10000 })
  const [method, setMethod] = useState<'QR' | 'CASH'>('CASH')
  const [plan, setPlan] = useState<'FULL' | 'DEPOSIT'>('FULL')
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t) }, [])
  const update = useMutation({
    mutationFn: (action: 'select' | 'confirm' | 'cancel') => {
      if (action === 'cancel') return LiveApi.cancelHold(id)
      if (action === 'confirm') {
        if (!q.data?.intent) throw new Error('Chưa có yêu cầu thanh toán.')
        return LiveApi.confirmQr(id, q.data.intent.id)
      }
      return LiveApi.selectPayment(id, method, plan)
    },
    onSuccess: (data: PaymentSummary) => client.setQueryData(key, data),
    onError: () => client.invalidateQueries({ queryKey: key }),
  })
  if (q.isLoading) return <p>Đang tải đơn...</p>
  if (q.error) return <div className="card"><p className="err">{q.error.message}</p><button className="btn" onClick={() => q.refetch()}>Thử lại</button><Link className="btn" to="/my-bookings">Tra cứu mã khác</Link></div>
  const r = q.data
  if (!r) return null
  const serverNow = Date.parse(r.serverTime) + Math.max(0, now - q.dataUpdatedAt)
  const left = r.holdExpiresAt ? Math.max(0, Math.ceil((Date.parse(r.holdExpiresAt) - serverNow) / 1000)) : 0
  const payable = r.reservationStatus === 'PENDING_PAYMENT' && !r.expired && left > 0
  return <div className="card narrow">
    <h1>Đơn đặt phòng</h1><p>Mã đơn: <b style={{ overflowWrap: 'anywhere' }}>{r.code}</b></p>
    <p>Trạng thái: <b>{r.expired ? 'Hết hạn giữ phòng' : STATUS[r.reservationStatus] ?? r.reservationStatus}</b></p>
    {payable && <p>Thời gian giữ phòng: {Math.floor(left / 60)}:{String(left % 60).padStart(2, '0')}</p>}
    <p>Tổng tiền: <b>{vnd(r.totalAmount)}</b></p><p>Đã trả: {vnd(r.paidAmount)}</p><p>Còn phải trả: {vnd(r.remainingAmount)}</p>
    {payable && <>
      <label>Phương thức<select value={method} onChange={e => setMethod(e.target.value as 'QR' | 'CASH')}>
        <option value="CASH">Tiền mặt tại khách sạn</option><option value="QR">QR mô phỏng (không chuyển tiền thật)</option>
      </select></label>
      <label>Mức thanh toán<select value={plan} onChange={e => setPlan(e.target.value as 'FULL' | 'DEPOSIT')}>
        <option value="FULL">Toàn bộ · {vnd(r.totalAmount)}</option><option value="DEPOSIT">Đặt cọc 30% · {vnd(r.depositAmount)}</option>
      </select></label>
      <button className="btn primary" disabled={update.isPending || q.isFetching} onClick={() => update.mutate('select')}>Xác nhận lựa chọn</button>
      {r.intent?.method === 'QR' && r.intent.state === 'ACTIVE' && <div className="card">
        <p>QR mô phỏng · {vnd(r.intent.amount)}. Thao tác này chỉ xác nhận giao dịch thử nghiệm.</p>
        <button className="btn" disabled={update.isPending || q.isFetching} onClick={() => update.mutate('confirm')}>Xác nhận thanh toán mô phỏng</button>
      </div>}
    </>}
    {r.reservationStatus === 'PENDING_PAYMENT' && r.paidAmount === 0 &&
      <p><button className="btn" disabled={update.isPending} onClick={() => { if (confirm('Hủy đơn giữ phòng này?')) update.mutate('cancel') }}>Hủy giữ phòng</button></p>}
    {r.intent?.method === 'CASH' && r.paidAmount === 0 && r.reservationStatus === 'CONFIRMED' && <p>Đơn đã xác nhận. Bạn sẽ thanh toán tiền mặt tại khách sạn.</p>}
    {update.error && <p className="err" role="alert">{update.error.message}</p>}
    <p><Link to="/my-bookings">Tra cứu đơn khác</Link> · <Link to="/search">Tìm phòng</Link></p>
  </div>
}
