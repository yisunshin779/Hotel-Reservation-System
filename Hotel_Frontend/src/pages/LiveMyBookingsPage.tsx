import ReviewDialog from '../components/ReviewDialog'
import Stars from '../components/Stars'
import { ReviewApi } from '../api/hotel'
import type { RoomHistory } from '../api/history'
import SelectField from '../components/controls/SelectField'
import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { HistoryApi } from '../api/history'
import { useAuth } from '../store/auth'
import { vnd } from '../lib'
import PageHead from '../components/PageHead'
import { HistoryNav, HistoryCode, HistoryPager, ROOM_STATUS, PAYMENT_STATUS, historyDate } from '../components/HistoryControls'
import './BookingHistory.css'

export default function LiveMyBookingsPage({ feedbackOnly = false }: { feedbackOnly?: boolean }) {
  const user = useAuth(s => s.user)
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const [reviewing, setReviewing] = useState<RoomHistory | null>(null)
  const reviews = useQuery({ queryKey: ['my-live-reviews', user?.id], queryFn: ReviewApi.mine, enabled: !!user })
  const [search, setSearch] = useState('')
  const [lookup, setLookup] = useState('')
  const [filter, setFilter] = useState({ page: 0, size: 10, search: '', paymentStatus: 'ALL', status: feedbackOnly || params.get('status') === 'CHECKED_OUT' ? 'CHECKED_OUT' : 'ALL' })
  const q = useQuery({ queryKey: ['my-booking-history', user?.id, filter], queryFn: () => HistoryApi.rooms(filter), enabled: !!user, refetchInterval: 10000 })
  return <div className="booking-history"><PageHead title={feedbackOnly ? 'Đánh giá kỳ nghỉ' : 'Đơn của tôi'} sub={feedbackOnly ? 'Chia sẻ trải nghiệm sau lưu trú và xem lại những đánh giá bạn đã gửi.' : 'Quản lý đặt phòng và lịch dịch vụ trong cùng một nơi.'}
    crumbs={[{ to: '/', label: 'Trang chủ' }, { label: feedbackOnly ? 'Đánh giá kỳ nghỉ' : 'Đơn của tôi' }]} actions={feedbackOnly ? <Link className="btn" to="/my-bookings">Xem đơn của tôi</Link> : <Link className="btn primary" to="/search">Đặt phòng mới</Link>} />
    {!feedbackOnly && <HistoryNav />}
    <p className="history-note">{feedbackOnly ? 'Mỗi kỳ nghỉ đã trả phòng được đánh giá một lần. Nhận xét của bạn được gửi tới khách sạn để cải thiện dịch vụ.' : 'Sau khi trả phòng, bạn có thể chấm sao và gửi nhận xét ngay tại từng đơn bên dưới.'}</p>
    {!feedbackOnly && <form className="card history-filters" onSubmit={e => { e.preventDefault(); setFilter({ ...filter, page: 0, search: search.trim() }) }}>
      <label>Tìm trong lịch sử<input value={search} onChange={e => setSearch(e.target.value)} placeholder="Mã đơn, chi nhánh, hạng phòng" /></label>
      <label>Thanh toán<SelectField value={filter.paymentStatus} onChange={e => setFilter({ ...filter, page: 0, paymentStatus: e.target.value })}><option value="ALL">Tất cả trạng thái</option>{Object.entries(PAYMENT_STATUS).filter(([key]) => key !== 'NOT_REQUESTED').map(([key, label]) => <option key={key} value={key}>{label}</option>)}</SelectField></label>
      <label>Đặt phòng<SelectField value={filter.status} onChange={e => setFilter({ ...filter, page: 0, status: e.target.value })}><option value="ALL">Tất cả đơn</option>{Object.entries(ROOM_STATUS).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</SelectField></label>
      <button className="btn primary">Tìm kiếm</button>
    </form>}
    <div className="history-list-heading"><span>{q.data ? q.data.total + (feedbackOnly ? ' kỳ nghỉ đã hoàn thành' : ' đơn khớp bộ lọc') : feedbackOnly ? 'Kỳ nghỉ của bạn' : 'Lịch sử đặt phòng'}</span><button className="btn" disabled={q.isFetching} onClick={() => q.refetch()}>{q.isFetching ? 'Đang cập nhật...' : 'Làm mới'}</button></div>
    {q.isLoading && <p role="status">{feedbackOnly ? 'Đang tải kỳ nghỉ...' : 'Đang tải lịch sử đặt phòng...'}</p>}
    {q.error && <p className="err" role="alert">{q.error.message}</p>}
    {q.isSuccess && !q.data.items.length && (feedbackOnly ? <div className="card history-empty feedback-empty">
      <span className="feedback-empty-star" aria-hidden="true">☆</span>
      <h2>Chưa có kỳ nghỉ đủ điều kiện đánh giá</h2>
      <p>Kỳ nghỉ sẽ xuất hiện ở đây sau khi lễ tân hoàn tất trả phòng.<br />Các đơn đang chờ thanh toán, đã xác nhận hoặc đang lưu trú chưa thể viết đánh giá.</p>
      <Link className="btn primary" to="/my-bookings">Xem trạng thái đơn của tôi</Link>
    </div> : <div className="card history-empty"><h2>Chưa có đơn phù hợp</h2><p>{filter.search || filter.paymentStatus !== 'ALL' || filter.status !== 'ALL' ? 'Hãy thử từ khóa hoặc bộ lọc khác.' : 'Các đơn đặt phòng của bạn sẽ xuất hiện tại đây, không cần nhớ mã đơn.'}</p><Link className="btn primary" to="/search">Tìm phòng trống</Link></div>)}
    <div className="history-list">{q.data?.items.map(b => <article className="card history-card" key={b.reservationId}>
      <div className="history-card-top"><HistoryCode code={b.code} /><span className={'history-badge state-' + b.reservationStatus.toLowerCase()}>{ROOM_STATUS[b.reservationStatus] ?? b.reservationStatus}</span></div>
      <h2>{b.branchName}</h2><p className="history-room-name">{b.roomTypeName || 'Đặt phòng'}</p>
      <div className="history-info"><span>Nhận phòng <b>{historyDate(b.checkIn)}</b></span><span>Trả phòng <b>{historyDate(b.checkOut)}</b></span><span>Ngày đặt <b>{historyDate(b.createdAt)}</b></span></div>
      {feedbackOnly && <Link className="btn" to={'/pay/' + encodeURIComponent(b.code)}>Chi tiết kỳ nghỉ & đánh giá</Link>}
      {!feedbackOnly && <div className="history-card-bottom"><div><span className={'history-badge payment-' + b.paymentStatus.toLowerCase()}>{PAYMENT_STATUS[b.paymentStatus] ?? b.paymentStatus}</span><dl className="history-money"><div><dt>Tổng tiền</dt><dd>{vnd(b.totalAmount)}</dd></div><div><dt>Đã thu</dt><dd>{vnd(b.paidAmount)}</dd></div>{b.refundAmount > 0 && <div><dt>Đã hoàn</dt><dd>{vnd(b.refundAmount)}</dd></div>}<div><dt>Còn phải trả</dt><dd>{vnd(b.remainingAmount)}</dd></div></dl></div>
        <Link className={'btn ' + (b.reservationStatus === 'PENDING_PAYMENT' ? 'primary' : '')} to={'/pay/' + encodeURIComponent(b.code)}>{b.reservationStatus === 'PENDING_PAYMENT' ? 'Tiếp tục thanh toán' : 'Xem chi tiết đơn'}</Link>
      </div>}
      {b.reservationStatus === 'CHECKED_OUT' && <div className="history-feedback">
        {reviews.isPending ? <p>Đang kiểm tra đánh giá...</p> : reviews.error ? <p className="err" role="alert">Chưa tải được đánh giá. <button className="btn" onClick={() => reviews.refetch()}>Thử lại</button></p> : (() => {
          const review = reviews.data?.find(item => item.reservationId === String(b.reservationId))
          return review ? <div className="history-feedback-saved"><Stars value={review.rating} /><small>Đã gửi đánh giá</small>{review.comment && <p>{review.comment}</p>}</div> : b.canReview === false ? <p>Đơn này chưa đủ điều kiện hoặc đã hết hạn gửi đánh giá (30 ngày sau trả phòng).</p> : <>
            <div><h3>Bạn hài lòng với kỳ nghỉ chứ?</h3><p>Chia sẻ trải nghiệm để khách sạn phục vụ tốt hơn.</p></div>
            <button className="btn primary" onClick={() => { setReviewing(b) }}>Viết đánh giá</button>
          </>
        })()}
      </div>}
    </article>)}</div>
    {q.data && <HistoryPager page={filter.page} size={filter.size} total={q.data.total} busy={q.isFetching} onPage={page => setFilter({ ...filter, page })} />}
    {!feedbackOnly && <details className="card history-manual-lookup"><summary>Tra cứu nhanh bằng mã đơn</summary><form onSubmit={e => { e.preventDefault(); if (lookup.trim()) navigate('/pay/' + encodeURIComponent(lookup.trim())) }}><label>Mã đơn đặt phòng<input value={lookup} onChange={e => setLookup(e.target.value)} required /></label><button className="btn" disabled={!lookup.trim()}>Tra cứu</button></form></details>}
    {!feedbackOnly && <p className="history-note">Chuyển khoản ngân hàng chỉ được ghi nhận đã thanh toán sau khi đối soát. Số đã thu và hoàn tiền lấy từ các giao dịch đã được hệ thống ghi nhận.</p>}
    {reviewing && <ReviewDialog reservationId={String(reviewing.reservationId)} code={reviewing.code}
      roomTypeName={reviewing.roomTypeName} onClose={() => setReviewing(null)} />}
  </div>
}
