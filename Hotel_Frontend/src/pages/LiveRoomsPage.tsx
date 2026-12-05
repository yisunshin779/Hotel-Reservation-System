import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { LiveApi } from '../api/backend'
import type { LiveRoom, SearchCriteria } from '../api/backend'
import { Ops } from '../api/operations'
import { RoleRequestsApi } from '../api/hotel'
import DateField from '../components/controls/DateField'
import SelectField from '../components/controls/SelectField'
import PageHead from '../components/PageHead'
import { State } from '../components/OperationsUI'
import { safeImage } from '../lib/operations'
import { today, vnd } from '../lib'
import { useAuth } from '../store/auth'

import { photo, defaultCriteria, criteriaQuery } from '../lib/roomDisplay'
export default function LiveRoomsPage() {
  const role = useAuth(state => state.user?.role)
  const staff = !!role && role !== 'guest'
  const [form, setForm] = useState(defaultCriteria), [criteria, setCriteria] = useState(defaultCriteria)
  const branches = useQuery({ queryKey: ['registration-branches'], queryFn: RoleRequestsApi.branches, enabled: !staff })
  const rooms = useQuery({ queryKey: ['operations', 'public-rooms', criteria], queryFn: () => LiveApi.search(criteria) })
  return <div className="op-page"><PageHead title="Hạng phòng" sub={staff ? 'Xem không gian nghỉ dưỡng và đánh giá từ khách đã lưu trú.' : 'Chọn ngày và chi nhánh để xem các hạng phòng còn chỗ, giá và đánh giá từ khách đã lưu trú.'} crumbs={[{ to: '/', label: 'Trang chủ' }, { label: 'Hạng phòng' }]} />
    {!staff && <form className="card op-form" onSubmit={e => { e.preventDefault(); if (JSON.stringify(form) === JSON.stringify(criteria)) rooms.refetch(); else setCriteria({ ...form }) }}>
      <div className="op-grid"><label>Chi nhánh<SelectField value={form.chiNhanhId ?? ''} onChange={e => setForm({ ...form, chiNhanhId: e.target.value ? +e.target.value : undefined })}>
        <option value="">Tất cả chi nhánh</option>{branches.data?.map(b => <option key={b.id} value={b.id}>{b.name}</option>)}</SelectField></label>
      <label>Nhận phòng<DateField required min={today()} value={form.ngayNhan} onChange={e => setForm({ ...form, ngayNhan: e.target.value })} /></label>
      <label>Trả phòng<DateField required min={form.ngayNhan} value={form.ngayTra} onChange={e => setForm({ ...form, ngayTra: e.target.value })} /></label>
      <label>Số khách<input type="number" min={1} required value={form.soNguoiLon} onChange={e => setForm({ ...form, soNguoiLon: +e.target.value })} /></label></div>
      <button className="btn primary" disabled={rooms.isFetching || form.ngayTra <= form.ngayNhan}>Xem phòng trống</button>
    </form>}{!staff && <State error={branches.error} retry={() => branches.refetch()} />}<State pending={rooms.isPending} error={rooms.error} retry={() => rooms.refetch()} />
    {rooms.isSuccess && !rooms.data.length && <div className="card"><h2>{staff ? 'Chưa có hạng phòng để hiển thị' : 'Chưa có phòng phù hợp trong kỳ ở này'}</h2>{!staff && <p>Thử đổi ngày, chi nhánh hoặc số khách để tìm phòng khác.</p>}</div>}
    <div className="op-list">{rooms.data?.map(room => <RoomTile key={room.id} room={room} criteria={criteria} staff={staff} />)}</div>
  </div>
}
function RoomTile({ room, criteria, staff }: { room: LiveRoom; criteria: SearchCriteria; staff: boolean }) {
  const details = useQuery({ queryKey: ['operations', 'public-room', room.id, criteria, 1], queryFn: () => Ops.publicRoom(room.id, { ...criteria, reviewPage: 1 }) })
  const metadata = details.data?.roomType
  const image = metadata?.images.map(safeImage).find(Boolean)
  return <article className="room-card"><div className="rv"><img src={image || photo(room.tenLoaiPhong)} alt={'Phòng ' + room.tenLoaiPhong} loading="lazy" onError={e => { if (e.currentTarget.src !== photo(room.tenLoaiPhong)) e.currentTarget.src = photo(room.tenLoaiPhong) }} /></div>
    <div className="rc-info"><small>{room.branchName}</small><h2>{room.tenLoaiPhong}</h2><p>{metadata?.description || 'Xem thông tin tiện nghi, điều kiện lưu trú và chính sách đặt phòng.'}</p>
      <p>{room.sucChua} khách/phòng{staff ? '' : ` · Còn ${room.tongSoPhong} phòng`}</p>{metadata?.amenities.slice(0, 4).map(a => <span key={a} className="tag">{a}</span>)}
      {!image && <small className="mut">Ảnh minh họa hạng phòng</small>}
    </div><div className="rc-price">{!staff && <><small>{room.soDem} đêm · {room.soLuongPhong} phòng</small><p className="price">{vnd(room.tongGiaKyO)}</p></>}<Link className="btn primary" to={'/rooms/' + encodeURIComponent(room.id) + '?' + criteriaQuery(criteria)}>{staff ? 'Xem phòng & đánh giá' : 'Xem chi tiết'}</Link></div>
  </article>
}
