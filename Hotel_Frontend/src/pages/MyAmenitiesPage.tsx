import SelectField from '../components/controls/SelectField'
import { useLocation, Link } from 'react-router-dom'
import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AmenityApi } from '../api/amenities'
import type { AmenityBooking } from '../api/amenities'
import { BACKEND_ENABLED } from '../api/backend'
import { HistoryApi } from '../api/history'
import type { ServiceHistory } from '../api/history'
import { useAuth } from '../store/auth'
import PageHead from '../components/PageHead'
import { HistoryNav, HistoryCode, HistoryPager, SERVICE_STATUS, historyDate } from '../components/HistoryControls'
import './BookingHistory.css'

export default function MyAmenitiesPage() {
  const user = useAuth(s => s.user)!
  const created = (useLocation().state as { created?: boolean } | null)?.created
  const client = useQueryClient()
  const [local, setLocal] = useState(() => AmenityApi.mine(user.id))
  const [search, setSearch] = useState('')
  const [filter, setFilter] = useState({ page: 0, size: 10, search: '', status: 'ALL' })
  const queryKey = ['my-service-history', user.id, filter]
  const q = useQuery({ queryKey, queryFn: () => HistoryApi.services(filter), enabled: BACKEND_ENABLED, refetchInterval: 15000 })
  const cancel = useMutation({ mutationFn: HistoryApi.cancelService, onSuccess: () => client.invalidateQueries({ queryKey: ['my-service-history', user.id] }) })
  const legacyCode = (b: { id: string }) => 'DV-' + b.id.replaceAll('-', '')
  const localList = local.filter(b => (filter.status === 'ALL' || (b.status ?? 'PENDING') === filter.status) && (legacyCode(b) + ' ' + (AmenityApi.get(b.amenityId)?.name ?? '')).toLowerCase().includes(filter.search.toLowerCase()))
  function card(booking: ServiceHistory | AmenityBooking, remote: boolean) {
    const item = AmenityApi.get(booking.amenityId)
    const status = booking.status ?? 'PENDING'
    return <article className="card history-card" key={(remote ? 'server:' : 'local:') + booking.id}>
      <div className="history-card-top"><HistoryCode code={remote ? (booking as ServiceHistory).code : legacyCode(booking)} /><span className={'history-badge state-' + status.toLowerCase()}>{SERVICE_STATUS[status] ?? status}</span></div>
      <h2>{item?.name ?? 'Dịch vụ'}</h2>{remote && <p className="history-room-name">{(booking as ServiceHistory).branchName}</p>}
      <div className="history-info"><span>Ngày sử dụng <b>{historyDate(booking.date)}</b></span><span>Giờ dự kiến <b>{booking.time.slice(0, 5)}</b></span><span>Số khách <b>{booking.guests} người</b></span><span>Ngày đặt <b>{historyDate(booking.createdAt)}</b></span></div>
      {booking.note && <p className="history-service-note">Ghi chú: {booking.note}</p>}
      {remote && (booking as ServiceHistory).decisionNote && <p className="history-service-note">Phản hồi từ chi nhánh: {(booking as ServiceHistory).decisionNote}</p>}
      <div className="history-card-bottom"><div><span className="history-badge payment-not_requested">Chưa phát sinh thanh toán</span><p className="history-note">{remote ? 'Yêu cầu đã được lưu trong tài khoản. Giá và khả năng nhận lịch cần được chi nhánh xác nhận.' : 'Lịch cũ lưu trên thiết bị này, chưa được gửi tới khách sạn.'}</p></div>
        {status === 'PENDING' && <button className="btn" disabled={cancel.isPending} onClick={() => {
          if (!confirm('Hủy yêu cầu đặt lịch này? Lịch sử vẫn được giữ lại.')) return
          if (remote) cancel.mutate(booking.id)
          else { AmenityApi.cancel(booking.id, user.id); setLocal(AmenityApi.mine(user.id)) }
        }}>Hủy lịch</button>}
      </div>
    </article>
  }
  const noResults = BACKEND_ENABLED ? q.isSuccess && !q.data.items.length && !localList.length : !localList.length
  return <div className="booking-history amenities-page"><PageHead title="Đơn của tôi" sub="Quản lý đặt phòng và lịch dịch vụ trong cùng một nơi."
    crumbs={[{ to: '/', label: 'Trang chủ' }, { label: 'Đơn của tôi' }]} actions={<Link className="btn primary" to="/amenities">Đặt thêm dịch vụ</Link>} />
    <HistoryNav />
    {created && <p className="ok-msg" role="status">{BACKEND_ENABLED ? 'Đã lưu yêu cầu đặt lịch vào tài khoản. Đang chờ chi nhánh xác nhận.' : 'Đã lưu yêu cầu đặt lịch trên trình duyệt. Khách sạn chưa xác nhận lịch này.'}</p>}
    <form className="card history-filters service-history-filters" onSubmit={e => { e.preventDefault(); setFilter({ ...filter, page: 0, search: search.trim() }) }}>
      <label>Tìm lịch dịch vụ<input value={search} onChange={e => setSearch(e.target.value)} placeholder="Mã đơn, chi nhánh hoặc mã dịch vụ" /></label><label>Trạng thái<SelectField value={filter.status} onChange={e => setFilter({ ...filter, page: 0, status: e.target.value })}><option value="ALL">Tất cả lịch</option>{Object.entries(SERVICE_STATUS).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</SelectField></label><button className="btn primary">Tìm kiếm</button>
    </form>
    {BACKEND_ENABLED && <div className="history-list-heading"><span>{q.data ? q.data.total + ' lịch khớp bộ lọc' : 'Lịch dịch vụ trong tài khoản'}</span><button className="btn" disabled={q.isFetching} onClick={() => q.refetch()}>Làm mới</button></div>}
    {q.isLoading && BACKEND_ENABLED && <p role="status">Đang tải lịch dịch vụ...</p>}
    {q.error && <p className="err" role="alert">{q.error.message}</p>}{cancel.error && <p className="err" role="alert">{cancel.error.message}</p>}
    {noResults && <div className="card amenity-empty"><h2>Chưa có lịch phù hợp</h2><p>Lịch đã đặt sẽ xuất hiện tại đây, không cần nhập mã để xem.</p><Link className="btn primary" to="/amenities">Khám phá dịch vụ</Link></div>}
    <div className="history-list">{BACKEND_ENABLED && q.data?.items.map(b => card(b, true))}{!BACKEND_ENABLED && localList.map(b => card(b, false))}</div>
    {BACKEND_ENABLED && q.data && <HistoryPager page={filter.page} size={filter.size} total={q.data.total} busy={q.isFetching} onPage={page => setFilter({ ...filter, page })} />}
    {BACKEND_ENABLED && !!localList.length && <section className="history-legacy"><h2>Lịch cũ trên thiết bị này</h2><div className="history-list">{localList.map(b => card(b, false))}</div></section>}
  </div>
}
