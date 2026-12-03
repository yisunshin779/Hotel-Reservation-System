import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { HistoryApi } from '../api/history'
import { useAuth } from '../store/auth'
import { vnd } from '../lib'
import PageHead from '../components/PageHead'
import { HistoryNav, HistoryCode, HistoryPager, ROOM_STATUS, PAYMENT_STATUS, historyDate } from '../components/HistoryControls'
import './BookingHistory.css'

export default function LiveMyBookingsPage() {
  const user = useAuth(s => s.user)
  const navigate = useNavigate()
  const [search, setSearch] = useState('')
  const [lookup, setLookup] = useState('')
  const [filter, setFilter] = useState({ page: 0, size: 10, search: '', paymentStatus: 'ALL', status: 'ALL' })
  const q = useQuery({ queryKey: ['my-booking-history', user?.id, filter], queryFn: () => HistoryApi.rooms(filter), enabled: !!user, refetchInterval: 10000 })
  return <div className="booking-history"><PageHead title="Đơn của tôi" sub="Quản lý đặt phòng và lịch dịch vụ trong cùng một nơi."
    crumbs={[{ to: '/', label: 'Trang chủ' }, { label: 'Đơn của tôi' }]} actions={<Link className="btn primary" to="/search">Đặt phòng mới</Link>} />
    <HistoryNav />
    <form className="card history-filters" onSubmit={e => { e.preventDefault(); setFilter({ ...filter, page: 0, search: search.trim() }) }}>
      <label>Tìm trong lịch sử<input value={search} onChange={e => setSearch(e.target.value)} placeholder="Mã đơn, chi nhánh, hạng phòng" /></label>
      <label>Thanh toán<select value={filter.paymentStatus} onChange={e => setFilter({ ...filter, page: 0, paymentStatus: e.target.value })}><option value="ALL">Tất cả trạng thái</option>{Object.entries(PAYMENT_STATUS).filter(([key]) => key !== 'NOT_REQUESTED').map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></label>
      <label>Đặt phòng<select value={filter.status} onChange={e => setFilter({ ...filter, page: 0, status: e.target.value })}><option value="ALL">Tất cả đơn</option>{Object.entries(ROOM_STATUS).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></label>
      <button className="btn primary">Tìm kiếm</button>
    </form>
    <div className="history-list-heading"><span>{q.data ? q.data.total + ' đơn khớp bộ lọc' : 'Lịch sử đặt phòng'}</span><button className="btn" disabled={q.isFetching} onClick={() => q.refetch()}>{q.isFetching ? 'Đang cập nhật...' : 'Làm mới'}</button></div>
    {q.isLoading && <p role="status">Đang tải lịch sử đặt phòng...</p>}
    {q.error && <p className="err" role="alert">{q.error.message}</p>}
    {q.isSuccess && !q.data.items.length && <div className="card history-empty"><h2>Chưa có đơn phù hợp</h2><p>{filter.search || filter.paymentStatus !== 'ALL' || filter.status !== 'ALL' ? 'Hãy thử từ khóa hoặc bộ lọc khác.' : 'Các đơn đặt phòng của bạn sẽ xuất hiện tại đây, không cần nhớ mã đơn.'}</p><Link className="btn primary" to="/search">Tìm phòng trống</Link></div>}
    <div className="history-list">{q.data?.items.map(b => <article className="card history-card" key={b.reservationId}>
      <div className="history-card-top"><HistoryCode code={b.code} /><span className={'history-badge state-' + b.reservationStatus.toLowerCase()}>{ROOM_STATUS[b.reservationStatus] ?? b.reservationStatus}</span></div>
      <h2>{b.branchName}</h2><p className="history-room-name">{b.roomTypeName || 'Đặt phòng'}</p>
      <div className="history-info"><span>Nhận phòng <b>{historyDate(b.checkIn)}</b></span><span>Trả phòng <b>{historyDate(b.checkOut)}</b></span><span>Ngày đặt <b>{historyDate(b.createdAt)}</b></span></div>
      <div className="history-card-bottom"><div><span className={'history-badge payment-' + b.paymentStatus.toLowerCase()}>{PAYMENT_STATUS[b.paymentStatus] ?? b.paymentStatus}</span><dl className="history-money"><div><dt>Tổng tiền</dt><dd>{vnd(b.totalAmount)}</dd></div><div><dt>Đã thu</dt><dd>{vnd(b.paidAmount)}</dd></div>{b.refundAmount > 0 && <div><dt>Đã hoàn</dt><dd>{vnd(b.refundAmount)}</dd></div>}<div><dt>Còn phải trả</dt><dd>{vnd(b.remainingAmount)}</dd></div></dl></div>
        <Link className={'btn ' + (b.reservationStatus === 'PENDING_PAYMENT' ? 'primary' : '')} to={'/pay/' + encodeURIComponent(b.code)}>{b.reservationStatus === 'PENDING_PAYMENT' ? 'Tiếp tục thanh toán' : 'Xem chi tiết đơn'}</Link>
      </div>
    </article>)}</div>
    {q.data && <HistoryPager page={filter.page} size={filter.size} total={q.data.total} busy={q.isFetching} onPage={page => setFilter({ ...filter, page })} />}
    <details className="card history-manual-lookup"><summary>Tra cứu nhanh bằng mã đơn</summary><form onSubmit={e => { e.preventDefault(); if (lookup.trim()) navigate('/pay/' + encodeURIComponent(lookup.trim())) }}><label>Mã đơn đặt phòng<input value={lookup} onChange={e => setLookup(e.target.value)} required /></label><button className="btn" disabled={!lookup.trim()}>Tra cứu</button></form></details>
    <p className="history-note">Chuyển khoản ngân hàng chỉ được ghi nhận đã thanh toán sau khi đối soát. Số đã thu và hoàn tiền lấy từ các giao dịch đã được hệ thống ghi nhận.</p>
  </div>
}
