import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useMutation, useQuery } from '@tanstack/react-query'
import { LiveApi } from '../api/backend'
import type { LiveRoom, SearchCriteria } from '../api/backend'
import { useAuth } from '../store/auth'
import { today, vnd } from '../lib'

export default function LiveSearchPage() {
  const user = useAuth(s => s.user)
  const navigate = useNavigate()
  const [form, setForm] = useState<SearchCriteria>({ ngayNhan: today(), ngayTra: '', soNguoiLon: 2, soTreEm: 0, soLuongPhong: 1 })
  const [criteria, setCriteria] = useState<SearchCriteria | null>(null)
  const [branch, setBranch] = useState('')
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
  const branches = [...new Map((query.data ?? []).map(r => [String(r.branchId), r.branchName])).entries()]
  const shown = (query.data ?? []).filter(r => !branch || String(r.branchId) === branch)
  return <><h1>Tìm phòng trống</h1>
    <p className="mut">Giá và số phòng trống được cập nhật theo ngày lưu trú.</p>
    <form className="search-card flat" onSubmit={e => { e.preventDefault(); if (valid) { setBranch(''); hold.reset(); if (JSON.stringify(criteria) === JSON.stringify(form)) query.refetch(); else setCriteria({ ...form }) } }}>
      <label>Nhận phòng<input type="date" required min={today()} value={form.ngayNhan} onChange={e => setForm({ ...form, ngayNhan: e.target.value })} /></label>
      <label>Trả phòng<input type="date" required min={form.ngayNhan} value={form.ngayTra} onChange={e => setForm({ ...form, ngayTra: e.target.value })} /></label>
      <label>Người lớn<input type="number" min={1} required value={form.soNguoiLon} onChange={e => setForm({ ...form, soNguoiLon: +e.target.value })} /></label>
      <label>Trẻ em<input type="number" min={0} required value={form.soTreEm} onChange={e => setForm({ ...form, soTreEm: +e.target.value })} /></label>
      <label>Số phòng<input type="number" min={1} required value={form.soLuongPhong} onChange={e => setForm({ ...form, soLuongPhong: +e.target.value })} /></label>
      <button className="btn primary" disabled={!valid || hold.isPending}>Tìm phòng</button>
    </form>
    {query.isFetching && <p role="status">Đang tìm phòng...</p>}
    {query.error && <p className="err" role="alert">{query.error.message}</p>}
    {hold.error && <p className="err" role="alert">{hold.error.message}</p>}
    {!!branches.length && <label>Chi nhánh<select value={branch} onChange={e => setBranch(e.target.value)}><option value="">Tất cả chi nhánh</option>{branches.map(([id, name]) => <option key={id} value={id}>{name}</option>)}</select></label>}
    {query.isSuccess && !shown.length && <div className="card">Không có phòng phù hợp. Hãy thử ngày hoặc số lượng khác.</div>}
    {shown.map(room => <article className="card" key={room.id}>
      <h2>{room.tenLoaiPhong}</h2><p>{room.branchName} · Tối đa {room.sucChua} khách/phòng · Còn {room.tongSoPhong} phòng</p>
      <p>{criteria?.ngayNhan} → {criteria?.ngayTra} · {room.soDem} đêm × {room.soLuongPhong} phòng</p>
      <p className="price">{vnd(room.tongGiaKyO)}</p>
      <details><summary>Giá theo đêm (mỗi phòng)</summary>{room.giaTheoDem.map(n => <p key={n.ngay}>{n.ngay}: {vnd(n.gia)}</p>)}</details>
      <button className="btn primary" disabled={hold.isPending || query.isFetching || !!query.error || user.role !== 'guest'}
        onClick={() => hold.mutate(room)}>{hold.isPending ? 'Đang giữ phòng...' : 'Giữ phòng và thanh toán'}</button>
    </article>)}
  </>
}
