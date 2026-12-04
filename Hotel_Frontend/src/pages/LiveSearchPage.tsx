import SelectField from '../components/controls/SelectField'
import DateField from '../components/controls/DateField'
import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useMutation, useQuery } from '@tanstack/react-query'
import { LiveApi } from '../api/backend'
import { HistoryApi } from '../api/history'
import type { LiveRoom, SearchCriteria } from '../api/backend'
import { useAuth } from '../store/auth'
import { today, vnd } from '../lib'

export default function LiveSearchPage() {
  const user = useAuth(s => s.user)
  const navigate = useNavigate()
  const [form, setForm] = useState<SearchCriteria>({ ngayNhan: today(), ngayTra: '', soNguoiLon: 2, soTreEm: 0, soLuongPhong: 1 })
  const [criteria, setCriteria] = useState<SearchCriteria | null>(null)
  const [branch, setBranch] = useState('')
  const [appliedBranch, setAppliedBranch] = useState('')
  const branches = useQuery({ queryKey: ['booking-branches', user?.id], queryFn: HistoryApi.branches, enabled: !!user })
  const query = useQuery({ queryKey: ['live-search', user?.id, criteria],
    queryFn: () => LiveApi.search(criteria!), enabled: !!criteria && !!user })
  const hold = useMutation({
    mutationFn: async (room: LiveRoom) => {
      if (!criteria) throw new Error('Hãy tìm phòng trước.')
      const storageKey = 'hrs-hold:' + user!.id + ':' + JSON.stringify([room.id, criteria])
      let key = sessionStorage.getItem(storageKey)
      if (!key) { key = crypto.randomUUID(); sessionStorage.setItem(storageKey, key) }
      const code = await LiveApi.hold(room, criteria, key)
      sessionStorage.removeItem(storageKey)
      return code
    },
    onSuccess: code => navigate('/pay/' + encodeURIComponent(code)),
  })
  if (!user) return <div className="card"><h1>Tìm phòng trống</h1><p>Đăng nhập để xem giá và giữ phòng.</p><Link className="btn primary" to="/login" state={{ from: '/search' }}>Đăng nhập</Link></div>
  const valid = form.ngayNhan >= today() && form.ngayTra > form.ngayNhan &&
    [form.soNguoiLon, form.soTreEm, form.soLuongPhong].every(Number.isInteger) &&
    form.soNguoiLon >= 1 && form.soTreEm >= 0 && form.soLuongPhong >= 1
  const shown = (query.data ?? []).filter(r => !appliedBranch || String(r.branchId) === appliedBranch)
  const changed = !!criteria && (branch !== appliedBranch || JSON.stringify(criteria) !== JSON.stringify(form))
  return <><h1>Tìm phòng trống</h1>
    <p className="mut">Giá và số phòng trống được cập nhật theo ngày lưu trú.</p>
    <form className="search-card flat live-room-search" onSubmit={e => { e.preventDefault(); if (valid) { setAppliedBranch(branch); hold.reset(); if (JSON.stringify(criteria) === JSON.stringify(form)) query.refetch(); else setCriteria({ ...form }) } }}>
      <label>Chi nhánh<SelectField value={branch} disabled={branches.isPending || hold.isPending} onChange={e => setBranch(e.target.value)}>
        <option value="">Tất cả chi nhánh</option>
        {branches.data?.map(b => <option key={b.id} value={b.id}>{b.name}</option>)}
      </SelectField></label>
      <label>Nhận phòng<DateField required min={today()} value={form.ngayNhan} onChange={e => setForm({ ...form, ngayNhan: e.target.value })} /></label>
      <label>Trả phòng<DateField required min={form.ngayNhan} value={form.ngayTra} onChange={e => setForm({ ...form, ngayTra: e.target.value })} /></label>
      <label>Người lớn<input type="number" min={1} required value={form.soNguoiLon} onChange={e => setForm({ ...form, soNguoiLon: +e.target.value })} /></label>
      <label>Trẻ em<input type="number" min={0} required value={form.soTreEm} onChange={e => setForm({ ...form, soTreEm: +e.target.value })} /></label>
      <label>Số phòng<input type="number" min={1} required value={form.soLuongPhong} onChange={e => setForm({ ...form, soLuongPhong: +e.target.value })} /></label>
      <button className="btn primary" disabled={!valid || hold.isPending}>Tìm phòng</button>
    </form>
    {branches.error && <p className="err" role="alert">Không tải được danh sách chi nhánh. <button type="button" className="btn" onClick={() => branches.refetch()}>Thử lại</button></p>}
    {changed && <p className="mut" role="status">Điều kiện đã thay đổi. Bấm Tìm phòng để cập nhật kết quả.</p>}
    {query.isFetching && <p role="status">Đang tìm phòng...</p>}
    {query.error && <p className="err" role="alert">{query.error.message}</p>}
    {hold.error && <p className="err" role="alert">{hold.error.message}</p>}
    {query.isSuccess && !shown.length && <div className="card">Không có phòng phù hợp. Hãy thử ngày hoặc số lượng khác.</div>}
    {shown.map(room => <article className="card" key={room.id}>
      <h2>{room.tenLoaiPhong}</h2><p>{room.branchName} · Tối đa {room.sucChua} khách/phòng · Còn {room.tongSoPhong} phòng</p>
      <p>{criteria?.ngayNhan} → {criteria?.ngayTra} · {room.soDem} đêm × {room.soLuongPhong} phòng</p>
      <p className="price">{vnd(room.tongGiaKyO)}</p>
      <details><summary>Giá theo đêm (mỗi phòng)</summary>{room.giaTheoDem.map(n => <p key={n.ngay}>{n.ngay}: {vnd(n.gia)}</p>)}</details>
      <button className="btn primary" disabled={changed || hold.isPending || query.isFetching || !!query.error || user.role !== 'guest'}
        onClick={() => hold.mutate(room)}>{hold.isPending ? 'Đang giữ phòng...' : 'Giữ phòng và thanh toán'}</button>
    </article>)}
  </>
}
