import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { HistoryApi } from '../../api/history'
import { SERVICE_STATUS } from '../../components/HistoryControls'
import SelectField from '../../components/controls/SelectField'
import { State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'

const NAMES: Record<string, string> = { pool: 'Bể bơi', restaurant: 'Nhà hàng', bar: 'Bar & lounge', sport: 'Sân thể thao' }
const FILTERS = ['PENDING', 'ALL', 'CONFIRMED', 'COMPLETED', 'REJECTED', 'CANCELLED']

export default function LiveAmenityRequestsPage() {
  const user = useActor()
  const [status, setStatus] = useState('PENDING')
  const [page, setPage] = useState(0)
  const query = useQuery({ queryKey: ['operations', user.id, 'amenity-requests', status, page],
    queryFn: () => HistoryApi.staffServices({ page, size: 20, status }), refetchInterval: 15000 })
  const decision = useCommand(HistoryApi.decideService)
  const decide = (id: string, action: 'CONFIRM' | 'REJECT' | 'COMPLETE') => {
    const note = action === 'REJECT' ? prompt('Lý do từ chối gửi cho khách:') : ''
    if (note === null || (action === 'REJECT' && !note.trim())) return
    decision.mutate({ id, action, note: note ?? '' })
  }
  return <div className="op-page">
    <header><h1>Đơn đặt tiện ích</h1><p>{user.role === 'admin' ? 'Yêu cầu tại tất cả chi nhánh.' : 'Yêu cầu của khách tại chi nhánh bạn phụ trách.'} Xác nhận lịch trước khi khách đến sử dụng.</p></header>
    <div className="op-actions"><label>Trạng thái <SelectField value={status} onChange={e => { setStatus(e.target.value); setPage(0) }}>
      {FILTERS.map(value => <option key={value} value={value}>{value === 'ALL' ? 'Tất cả' : SERVICE_STATUS[value]}</option>)}
    </SelectField></label><button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Tải lại</button></div>
    <State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
    {decision.error && <p className="err" role="alert">{decision.error.message}</p>}
    {query.isSuccess && query.data.items.length === 0 && <div className="card">Chưa có đơn tiện ích trong bộ lọc này.</div>}
    <div className="admin-task-list">{query.data?.items.map(({ booking, customerName, customerEmail }) => <article className="card" key={booking.id}>
      <h2>{NAMES[booking.amenityId] ?? booking.amenityId} · {booking.code}</h2>
      <p><b>{customerName}</b> · {customerEmail} · {booking.branchName}</p>
      <p>{booking.date} lúc {booking.time.slice(0, 5)} · {booking.guests} khách · {SERVICE_STATUS[booking.status] ?? booking.status}</p>
      {booking.note && <p>Khách ghi chú: {booking.note}</p>}
      {booking.decisionNote && <p>Phản hồi: {booking.decisionNote}</p>}
      {booking.status === 'PENDING' && <div className="op-actions"><button className="btn primary" disabled={decision.isPending} onClick={() => decide(booking.id, 'CONFIRM')}>Xác nhận lịch</button><button className="btn" disabled={decision.isPending} onClick={() => decide(booking.id, 'REJECT')}>Từ chối</button></div>}
      {booking.status === 'CONFIRMED' && <button className="btn" disabled={decision.isPending} onClick={() => decide(booking.id, 'COMPLETE')}>Đánh dấu hoàn thành</button>}
    </article>)}</div>
    {query.data && query.data.total > 20 && <div className="op-actions"><button className="btn" disabled={page === 0 || query.isFetching} onClick={() => setPage(page - 1)}>← Trước</button><span>Trang {page + 1} / {Math.ceil(query.data.total / 20)}</span><button className="btn" disabled={(page + 1) * 20 >= query.data.total || query.isFetching} onClick={() => setPage(page + 1)}>Sau →</button></div>}
  </div>
}
