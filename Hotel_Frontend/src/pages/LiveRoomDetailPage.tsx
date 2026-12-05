import { useState } from 'react'
import { Link, Navigate, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Ops } from '../api/operations'
import type { LiveRoom, SearchCriteria } from '../api/backend'
import { useAuth } from '../store/auth'
import DateField from '../components/controls/DateField'
import { Pager, State } from '../components/OperationsUI'
import { safeImage } from '../lib/operations'
import Stars from '../components/Stars'
import { defaultCriteria, photo, criteriaQuery } from '../lib/roomDisplay'
import { today, vnd } from '../lib'

export default function LiveRoomDetailPage() {
  const { id = '' } = useParams()
  return /^hotel:[1-9][0-9]*$/.test(id) ? <RoomDetail key={id} id={id} /> : <Navigate to="/rooms" replace />
}
function RoomDetail({ id }: { id: string }) {
  const [params] = useSearchParams()
  const user = useAuth(s => s.user), navigate = useNavigate()
  const staff = !!user && user.role !== 'guest'
  const defaults = defaultCriteria()
  const initial: SearchCriteria = { ...defaults, ngayNhan: params.get('ngayNhan') || defaults.ngayNhan, ngayTra: params.get('ngayTra') || defaults.ngayTra,
    soNguoiLon: Math.max(1, Number(params.get('soNguoiLon') || 2)), soTreEm: Math.max(0, Number(params.get('soTreEm') || 0)), soLuongPhong: Math.max(1, Number(params.get('soLuongPhong') || 1)) }
  const [form, setForm] = useState(initial), [criteria, setCriteria] = useState(initial), [page, setPage] = useState(1)
  const query = useQuery({ queryKey: ['operations', 'public-room', id, criteria, page], queryFn: () => Ops.publicRoom(id, { ...criteria, reviewPage: page }) })
  const d = query.data, changed = JSON.stringify(form) !== JSON.stringify(criteria)
  const book = () => {
    if (!d?.available || changed) return
    const q = d.quote
    const room: LiveRoom = { id, tenLoaiPhong: q.name, tongSoPhong: q.available, giaTienCoBan: q.basePrice, sucChua: q.capacity, soLuongPhong: q.quantity, soDem: q.nights, tongGiaKyO: q.total, branchId: q.branchId, branchName: q.branchName, giaTheoDem: q.prices.map(n => ({ ngay: n.date, gia: n.price })) }
    if (!user) navigate('/login', { state: { from: '/rooms/' + encodeURIComponent(id) + '?' + criteriaQuery(criteria) } })
    else navigate('/book', { state: { room, criteria } })
  }
  const images = d?.roomType.images.map(safeImage).filter(Boolean) ?? []
  return <div className="op-page"><Link to="/rooms">← Hạng phòng</Link><State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
    {d && <><header><small>{d.roomType.branchName}</small><h1>{d.roomType.name}</h1><p>{d.roomType.description}</p></header>
      <img className="op-hero" src={images[0] || photo(d.roomType.name)} alt={d.roomType.name} onError={e => { if (e.currentTarget.src !== photo(d.roomType.name)) e.currentTarget.src = photo(d.roomType.name) }} />
      {images.length > 1 && <div className="op-photos">{images.slice(1).map(url => <img key={url} src={url} alt={'Không gian ' + d.roomType.name} loading="lazy" />)}</div>}
      {!images.length && <small className="mut">Ảnh minh họa hạng phòng; khách sạn chưa cập nhật ảnh trong danh mục.</small>}
      <div className={staff ? 'op-page' : 'op-split'}><section className="card"><h2>Không gian và tiện nghi</h2><p>{d.roomType.area ? d.roomType.area + ' m² · ' : ''}{d.roomType.bedType || 'Liên hệ khách sạn để chọn giường'} · Tối đa {d.roomType.capacity} khách</p><p>{d.roomType.view}</p>
        {d.roomType.amenities.map(a => <span className="tag" key={a}>{a}</span>)}
        <h3>Chính sách hủy</h3>{d.cancellationPolicy ? <p>Miễn phí trước giờ nhận {d.cancellationPolicy.freeBeforeHours} giờ. Sau đó áp dụng phí {d.cancellationPolicy.lateFeePercent}% theo chính sách được chốt trong đơn.</p> : <p>Liên hệ khách sạn để xác nhận chính sách trước khi đặt.</p>}
      </section>{!staff && <form className="card op-form" onSubmit={e => { e.preventDefault(); setPage(1); if (!changed) query.refetch(); else setCriteria({ ...form }) }}>
        <h2>Kỳ ở của bạn</h2><label>Nhận phòng<DateField required min={today()} value={form.ngayNhan} onChange={e => setForm({ ...form, ngayNhan: e.target.value })} /></label>
        <label>Trả phòng<DateField required min={form.ngayNhan} value={form.ngayTra} onChange={e => setForm({ ...form, ngayTra: e.target.value })} /></label>
        <div className="op-grid"><label>Người lớn<input required min={1} type="number" value={form.soNguoiLon} onChange={e => setForm({ ...form, soNguoiLon: +e.target.value })} /></label>
        <label>Số phòng<input required min={1} type="number" value={form.soLuongPhong} onChange={e => setForm({ ...form, soLuongPhong: +e.target.value })} /></label></div>
        <button className="btn" disabled={query.isFetching || form.ngayTra <= form.ngayNhan}>Kiểm tra lại giá</button>
        {changed ? <p>Kiểm tra lại giá sau khi thay đổi kỳ ở.</p> : <><p className="price">{vnd(d.quote.total)}</p><p>{d.quote.nights} đêm · {d.quote.quantity} phòng · {d.available ? 'Còn phòng' : 'Chưa đủ phòng phù hợp'}</p></>}
        <button type="button" className="btn primary" disabled={changed || query.isFetching || !!query.error || !d.available || !!user && user.role !== 'guest'} onClick={book}>{user ? 'Tiếp tục đặt phòng' : 'Đăng nhập để đặt phòng'}</button>
      </form>}</div>
      <section className="card"><h2>Đánh giá từ kỳ nghỉ đã hoàn tất</h2><p>{d.reviews.averageScore == null ? 'Chưa có điểm đánh giá' : d.reviews.averageScore + '/5'} · {d.reviews.total} nhận xét</p>
        {d.reviews.items.map((r, i) => <article key={i}><Stars value={r.score} /><p className="op-note">{r.content || 'Khách đã chấm điểm kỳ nghỉ.'}</p><small>{new Date(r.createdAt).toLocaleDateString('vi-VN')}</small></article>)}
        <Pager page={page} size={d.reviews.pageSize} total={d.reviews.total} busy={query.isFetching} onPage={setPage} />
      </section></>}
  </div>
}
