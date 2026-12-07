import ReservationActions from '../components/ReservationActions'
import ReservationReview from '../components/ReservationReview'
import { Ops, download } from '../api/operations'
import { api } from '../api/client'
import { Result } from '../components/OperationsUI'
import { useCommand } from '../lib/operations'
import SelectField from '../components/controls/SelectField'
import { useEffect, useState } from 'react'
import { Link, useLocation, useParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { LiveApi } from '../api/backend'
import { useAuth } from '../store/auth'
import { vnd } from '../lib'
import { transferReference } from '../lib/vietqr'
import BankTransferCard from '../components/BankTransferCard'
import './PaymentPage.css'

const TRANSFER_ACCOUNT = {
  bankBin: import.meta.env.VITE_TRANSFER_BANK_BIN?.trim() || '970422',
  bankName: import.meta.env.VITE_TRANSFER_BANK_NAME?.trim() || 'MB Bank (Ngân hàng Quân Đội)',
  accountNumber: import.meta.env.VITE_TRANSFER_ACCOUNT_NUMBER?.trim() || '0338984557',
  accountName: import.meta.env.VITE_TRANSFER_ACCOUNT_NAME?.trim() || 'CONG TY TNHH KHACH SAN SU HOTEL',
}
const STATUS: Record<string, string> = { PENDING_PAYMENT: 'Chờ thanh toán', CONFIRMED: 'Đã xác nhận', CANCELLED: 'Đã hủy', EXPIRED: 'Hết hạn', CHECKED_IN: 'Đã nhận phòng', CHECKED_OUT: 'Đã trả phòng', NO_SHOW: 'Không đến' }
export default function LivePaymentPage() {
  const { id = '' } = useParams()
  return <PaymentDetails key={id} id={id} />
}

function PaymentDetails({ id }: { id: string }) {
  const user = useAuth(s => s.user)
  const client = useQueryClient()
  const key = ['live-payment', user?.id, id]
  const q = useQuery({ queryKey: key, queryFn: () => LiveApi.payment(id), refetchInterval: 10000 })
  const detail = useQuery({ queryKey: ['booking-detail', user?.id, id], queryFn: () => Ops.detail(id), enabled: !!q.data })
  const [method, setMethod] = useState<'TRANSFER' | 'CASH'>('TRANSFER')
  const routeState = useLocation().state as { plan?: string } | null
  const [plan, setPlan] = useState<'FULL' | 'DEPOSIT'>(routeState?.plan === 'DEPOSIT' ? 'DEPOSIT' : 'FULL')
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t) }, [])
  const update = useMutation({
    mutationFn: (action: 'cash' | 'cancel') => action === 'cancel'
      ? LiveApi.cancelHold(id)
      : LiveApi.selectPayment(id, 'CASH', plan),
    onSuccess: data => client.setQueryData(key, data),
    onError: () => client.invalidateQueries({ queryKey: key }),
  })
  const invoice = useCommand(async () => (await api.get('/v1/bookings/mine/' + encodeURIComponent(id) + '/invoice/export', { responseType: 'blob' })).data as Blob,
    blob => download(blob, 'hoa-don-' + id + '.html'))
  const r = q.data
  const serverNow = r ? Date.parse(r.serverTime) + Math.max(0, now - q.dataUpdatedAt) : now
  const left = r?.holdExpiresAt ? Math.max(0, Math.ceil((Date.parse(r.holdExpiresAt) - serverNow) / 1000)) : 0
  const expired = !!r && (r.expired || r.reservationStatus === 'EXPIRED' || (r.reservationStatus === 'PENDING_PAYMENT' && left === 0))
  useEffect(() => {
    if (!expired) return
    void client.invalidateQueries({ queryKey: ['live-payment', user?.id, id] })
    void client.invalidateQueries({ queryKey: ['booking-detail', user?.id, id] })
    void client.invalidateQueries({ queryKey: ['my-booking-history', user?.id] })
  }, [client, expired, id, user?.id])
  if (q.isLoading) return <p role="status">Đang tải thông tin thanh toán...</p>
  if (q.error && !q.data) return <div className="card"><p className="err" role="alert">{q.error.message}</p><button className="btn" onClick={() => q.refetch()}>Thử lại</button><Link className="btn" to="/my-bookings">Tra cứu mã khác</Link></div>
  if (!r) return null
  const payable = r.reservationStatus === 'PENDING_PAYMENT' && !expired && left > 0
  const amount = plan === 'DEPOSIT' ? r.depositAmount : r.totalAmount
  const status = expired ? 'Hết hạn giữ phòng' : STATUS[r.reservationStatus] ?? r.reservationStatus
  const reference = Number.isSafeInteger(r.reservationId) && r.reservationId > 0 ? transferReference(r.reservationId) : ''
  return <div className="payment-page op-page">
    <nav className="crumbs" aria-label="Đường dẫn"><Link to="/">Trang chủ</Link><span aria-hidden="true"> / </span><Link to="/my-bookings">Đặt phòng</Link><span aria-hidden="true"> / </span><span>Thanh toán</span></nav>
    <header className="payment-page-heading"><div><span className="payment-eyebrow">HOÀN TẤT KỲ NGHỈ CỦA BẠN</span><h1>Thanh toán đặt phòng</h1><p>Thông tin rõ ràng, thao tác dễ dàng.</p></div><span className="payment-status">{status}</span></header>
    {q.error && <p className="err" role="alert">Chưa cập nhật được trạng thái mới nhất. Vui lòng kiểm tra lại kết nối; không chuyển khoản khi đã hết thời gian giữ phòng.</p>}
    {detail.data && <section className="card"><h2>{detail.data.reservation.branchName}</h2>
      <p>{detail.data.reservation.checkIn} → {detail.data.reservation.checkOut}</p>
      <p>{detail.data.rooms.map(room => room.name + ' × ' + room.quantity).join(', ')}</p>
      <p>Người ở: {detail.data.guest.fullName} · {detail.data.guest.phone}</p>
      {detail.data.specialRequests && <p>Yêu cầu: {detail.data.specialRequests}</p>}
    </section>}
    {detail.error && <p className="err" role="alert">Chưa tải được chi tiết lưu trú. <button className="btn" onClick={() => detail.refetch()}>Thử lại</button></p>}
    <div className="payment-workspace"><div className="payment-main">
      {payable ? <>
        <section className="card payment-choice"><h2>Chọn phương thức thanh toán</h2>
          <fieldset className="payment-methods"><legend className="payment-sr-only">Phương thức thanh toán</legend>
            <label className={method === 'TRANSFER' ? 'selected' : ''}><input type="radio" name="payment-method" value="TRANSFER" checked={method === 'TRANSFER'} onChange={() => { setMethod('TRANSFER'); update.reset() }} /><span><b>Chuyển khoản QR</b><small>Quét mã bằng ứng dụng ngân hàng</small></span><span className="payment-method-mark" aria-hidden="true">QR</span></label>
            <label className={method === 'CASH' ? 'selected' : ''}><input type="radio" name="payment-method" value="CASH" checked={method === 'CASH'} onChange={() => { setMethod('CASH'); update.reset() }} /><span><b>Tiền mặt tại khách sạn</b><small>Thanh toán với nhân viên lễ tân</small></span></label>
          </fieldset>
          <label className="payment-plan">Mức thanh toán<SelectField value={plan} onChange={e => setPlan(e.target.value as 'FULL' | 'DEPOSIT')}>
            <option value="FULL">Thanh toán toàn bộ · {vnd(r.totalAmount)}</option><option value="DEPOSIT">Đặt cọc 30% · {vnd(r.depositAmount)}</option>
          </SelectField></label>
        </section>
        {method === 'TRANSFER' ? <BankTransferCard account={TRANSFER_ACCOUNT} amount={amount} reference={reference} orderCode={r.code} secondsLeft={left} /> : <section className="card payment-cash"><h2>Hẹn gặp bạn tại Sứ Hotel</h2><p>Xác nhận đặt phòng và thanh toán {vnd(amount)} bằng tiền mặt tại khách sạn. Thao tác này chưa ghi nhận đã thu tiền.</p><button className="btn primary" disabled={update.isPending || q.isFetching} onClick={() => update.mutate('cash')}>{update.isPending ? 'Đang xác nhận...' : 'Xác nhận trả tiền tại khách sạn'}</button></section>}
      </> : <section className="card payment-result" role="status" aria-live="polite"><div className="payment-result-symbol" aria-hidden="true">{r.paidAmount > 0 ? '✓' : 'i'}</div><h2>{status}</h2>
        {expired && <><p>Đã hết 15 phút giữ phòng mà đơn chưa được xác nhận thanh toán. Đơn này không còn giữ chỗ; bạn có thể tìm phòng khác và tạo đơn mới theo tình trạng phòng hiện tại.</p><div className="payment-recovery-actions"><Link className="btn primary" to="/search">Tìm phòng khác</Link><Link className="btn" to="/my-bookings">Xem đơn của tôi</Link></div><p>Không chuyển khoản theo mã QR cũ. Nếu đã chuyển tiền, giữ biên lai và liên hệ chi nhánh để đối soát.</p></>}
        {r.remainingAmount > 0 && r.paidAmount === 0 && r.reservationStatus === 'CONFIRMED' && <p>Đơn đã được xác nhận. Bạn sẽ thanh toán tại khách sạn.</p>}
        {r.paidAmount > 0 && <p>Hệ thống đã ghi nhận {vnd(r.paidAmount)} cho đơn đặt phòng này.</p>}
        {!expired && r.reservationStatus === 'CANCELLED' && <><p>Đơn này đã được hủy. Bạn có thể tìm phòng khác để tạo đơn mới.</p><div className="payment-recovery-actions"><Link className="btn primary" to="/search">Tìm phòng khác</Link><Link className="btn" to="/my-bookings">Xem đơn của tôi</Link></div></>}
      </section>}
      {update.error && <p className="err" role="alert">{update.error.message}</p>}
    </div>
    <aside className="card payment-summary" aria-labelledby="payment-summary-title"><span className="payment-eyebrow">THÔNG TIN ĐẶT PHÒNG</span><h2 id="payment-summary-title">Đơn của bạn</h2><div className="payment-order-code"><small>Mã đặt phòng</small><b>{r.code}</b></div>
      {payable && <div className={`payment-countdown ${left < 120 ? 'urgent' : ''}`}><span>Thời gian giữ phòng còn</span><strong aria-label={`Còn ${Math.floor(left / 60)} phút ${left % 60} giây`}>{String(Math.floor(left / 60)).padStart(2, '0')}<span>:</span>{String(left % 60).padStart(2, '0')}</strong><small>Không chuyển khoản sau khi hết thời gian giữ phòng.</small></div>}
      <dl className="payment-totals"><div><dt>Tổng tiền đặt phòng</dt><dd>{vnd(r.totalAmount)}</dd></div><div><dt>Đã thanh toán</dt><dd>{vnd(r.paidAmount)}</dd></div><div><dt>Còn phải trả</dt><dd>{vnd(expired && r.paidAmount === 0 ? 0 : r.remainingAmount)}</dd></div>
        {payable && <div className="payment-total-due"><dt>{plan === 'DEPOSIT' ? 'Đặt cọc lần này' : 'Thanh toán lần này'}</dt><dd>{vnd(amount)}</dd></div>}
      </dl>
      <button className="btn payment-refresh" disabled={q.isFetching || update.isPending} onClick={() => q.refetch()}>{q.isFetching ? 'Đang kiểm tra...' : 'Kiểm tra trạng thái thanh toán'}</button><p className="payment-refresh-note">Trạng thái cập nhật mỗi 10 giây. Kiểm tra trạng thái không tự xác nhận đã nhận tiền.</p>
      <Link className="payment-help" to="/branches">Liên hệ chi nhánh để được hỗ trợ</Link>
    </aside></div>
    {detail.data && <>{!expired && <ReservationActions code={id} detail={detail.data} />}
      {detail.data.actions.includes('INVOICE') && <section className="card"><h2>Hóa đơn kỳ nghỉ</h2><button className="btn" disabled={invoice.isPending} onClick={() => invoice.mutate(undefined)}>Tải hóa đơn</button><Result command={invoice} message="Đã tải hóa đơn." /></section>}
      {detail.data.reservation.status === 'CHECKED_OUT' && <ReservationReview code={id} detail={detail.data} />}
      <p><Link className="btn" to={'/support?booking=' + encodeURIComponent(id)}>Gửi yêu cầu hỗ trợ</Link></p>
    </>}
  </div>
}
