import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useMutation, useQuery } from '@tanstack/react-query'
import { LiveApi } from '../../api/backend'
import type { SearchCriteria } from '../../api/backend'
import { Ops } from '../../api/operations'
import type { WalkRequest, WalkCustomer } from '../../api/operations'
import { ApiError } from '../../api/client'
import { State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'
import DateField from '../../components/controls/DateField'
import SelectField from '../../components/controls/SelectField'
import { defaultCriteria } from '../../lib/roomDisplay'
import { today, vnd } from '../../lib'

export default function LiveWalkInPage() {
  const user = useActor(), navigate = useNavigate()
  const [criteria, setCriteria] = useState<SearchCriteria>({ ...defaultCriteria(), chiNhanhId: Number(user.branchId) })
  const [searched, setSearched] = useState<SearchCriteria | null>(null)
  const rooms = useQuery({ queryKey: ['operations', user.id, 'walk-search', searched], queryFn: () => LiveApi.search(searched!), enabled: !!searched })
  const [roomId, setRoomId] = useState('')
  const [lookup, setLookup] = useState({ phone: '', email: '' }), [customers, setCustomers] = useState<WalkCustomer[]>([])
  const [customer, setCustomer] = useState<number | null>(null)
  const [guest, setGuest] = useState({ fullName: '', email: '', phone: '', identityDocument: '' })
  const [mode, setMode] = useState<WalkRequest['paymentMode']>('PAY_AT_HOTEL'), [amount, setAmount] = useState(0), [received, setReceived] = useState(false)
  const [note, setNote] = useState(''), [promotion, setPromotion] = useState('')
  const find = useMutation({ mutationFn: () => Ops.walkCustomers(lookup.phone, lookup.email), onSuccess: setCustomers })
  const preview = useMutation({ mutationFn: Ops.walkPreview })
  const command = useCommand((request: WalkRequest) => Ops.walkConfirm(request, preview.data!.quoteToken), receipt => navigate('/dashboard/reservations?code=' + encodeURIComponent(receipt.code)))
  const request: WalkRequest = { draft: { branchId: Number(user.branchId), checkIn: criteria.ngayNhan, checkOut: criteria.ngayTra, guestCount: criteria.soNguoiLon, items: [{ roomTypeId: Number(roomId.slice(6)), quantity: criteria.soLuongPhong }] },
    customerId: customer, newGuest: customer == null ? guest : null, contact: { fullName: guest.fullName, phone: guest.phone, email: guest.email },
    specialRequests: note, promotionCode: promotion.trim() || null, paymentMode: mode, amountCollected: mode === 'PAY_AT_HOTEL' ? 0 : amount, method: 'CASH', received: mode !== 'PAY_AT_HOTEL' && received, checkInNow: false }
  const quoted = preview.data && JSON.stringify(preview.variables) === JSON.stringify(request)
  const busy = preview.isPending || command.isPending
  const validSelection = JSON.stringify(searched) === JSON.stringify(criteria) && rooms.data?.some(r => r.id === roomId)
  return <div className="op-page"><h1>Đặt phòng tại quầy</h1><p>Tạo đơn cho khách đến trực tiếp tại chi nhánh của bạn. Thủ tục nhận phòng được thực hiện sau khi tạo đơn.</p>
    <form className="card op-form" onSubmit={e => { e.preventDefault(); if (JSON.stringify(searched) === JSON.stringify(criteria)) rooms.refetch(); else setSearched({ ...criteria }) }}>
      <h2>1. Chọn kỳ ở</h2><div className="op-grid"><label>Nhận phòng<DateField min={today()} required value={criteria.ngayNhan} onChange={e => setCriteria({ ...criteria, ngayNhan: e.target.value })} /></label><label>Trả phòng<DateField min={criteria.ngayNhan} required value={criteria.ngayTra} onChange={e => setCriteria({ ...criteria, ngayTra: e.target.value })} /></label><label>Số khách<input type="number" required min={1} value={criteria.soNguoiLon} onChange={e => setCriteria({ ...criteria, soNguoiLon: +e.target.value })} /></label><label>Số phòng<input type="number" required min={1} value={criteria.soLuongPhong} onChange={e => setCriteria({ ...criteria, soLuongPhong: +e.target.value })} /></label></div>
      <button className="btn" disabled={rooms.isFetching || busy || criteria.ngayTra <= criteria.ngayNhan}>Tìm phòng tại chi nhánh</button><State pending={rooms.isFetching} error={rooms.error} />
      <label>Hạng phòng<SelectField value={roomId} disabled={busy} onChange={e => setRoomId(e.target.value)}><option value="">Chọn hạng phòng</option>{rooms.data?.map(r => <option key={r.id} value={r.id}>{r.tenLoaiPhong} · {vnd(r.tongGiaKyO)} · còn {r.tongSoPhong}</option>)}</SelectField></label>
      {rooms.isSuccess && !rooms.data.length && <p>Không còn phòng phù hợp; hãy chọn kỳ ở khác.</p>}
    </form>
    <section className="card op-form"><h2>2. Thông tin khách</h2><form className="op-form" onSubmit={e => { e.preventDefault(); if (!find.isPending) find.mutate() }}><div className="op-grid">
      <label>Tìm khách theo điện thoại<input value={lookup.phone} onChange={e => setLookup({ ...lookup, phone: e.target.value })} /></label><label>Hoặc email<input type="email" value={lookup.email} onChange={e => setLookup({ ...lookup, email: e.target.value })} /></label></div>
      <button className="btn" disabled={find.isPending || !lookup.phone.trim() && !lookup.email.trim()}>Tra khách đã có</button><State error={find.error} pending={find.isPending} />
      {find.isSuccess && !customers.length && <p>Chưa tìm thấy khách; nhập thông tin khách mới bên dưới.</p>}
      <label>Hồ sơ khách<SelectField value={customer ?? ''} disabled={busy} onChange={e => { const selected = customers.find(c => c.id === +e.target.value); setCustomer(selected?.id ?? null); if (selected) setGuest({ ...selected, email: selected.email || '', identityDocument: '' }) }}>
        <option value="">Tạo hồ sơ khách mới</option>{customers.map(c => <option key={c.id} value={c.id}>{c.fullName} · {c.phone}</option>)}</SelectField></label></form>
    </section>
    <form className="card op-form" onSubmit={e => { e.preventDefault(); if (!busy && validSelection) { if (quoted) command.mutate(request, { onError: error => { if (error instanceof ApiError && error.status && error.status < 500) preview.reset() } }); else preview.mutate(request) } }}>
      <fieldset disabled={busy}><div className="op-grid"><label>Họ tên người ở<input required maxLength={160} value={guest.fullName} onChange={e => setGuest({ ...guest, fullName: e.target.value })} /></label><label>Điện thoại người ở<input required maxLength={25} value={guest.phone} onChange={e => setGuest({ ...guest, phone: e.target.value })} /></label><label>Email (không bắt buộc)<input type="email" maxLength={254} value={guest.email} onChange={e => setGuest({ ...guest, email: e.target.value })} /></label>
      {customer == null && <label>CCCD / hộ chiếu<input required value={guest.identityDocument} onChange={e => setGuest({ ...guest, identityDocument: e.target.value })} /></label>}</div>
      <label>Yêu cầu đặc biệt<textarea rows={3} maxLength={1000} value={note} onChange={e => setNote(e.target.value)} /></label><label>Mã ưu đãi<input maxLength={40} value={promotion} onChange={e => setPromotion(e.target.value.toUpperCase())} /></label>
      <label>Kế hoạch thanh toán<SelectField value={mode} onChange={e => { setMode(e.target.value as typeof mode); setReceived(false) }}><option value="PAY_AT_HOTEL">Tạo đơn, thu tiền sau tại quầy</option><option value="DEPOSIT">Thu tiền cọc</option><option value="FULL">Thu toàn bộ</option></SelectField></label>
      {mode !== 'PAY_AT_HOTEL' && <><label>Tiền mặt đã nhận<input required type="number" min={0.01} step="0.01" value={amount} onChange={e => { setAmount(+e.target.value); setReceived(false) }} /></label><label><span><input type="checkbox" required checked={received} onChange={e => setReceived(e.target.checked)} /> Đã nhận đủ {vnd(amount)} tiền mặt</span></label></>}
      </fieldset>
      <State error={preview.error || command.error} />
      {quoted && <dl className="op-money"><div><dt>Tổng tiền</dt><dd>{vnd(preview.data!.total)}</dd></div><div><dt>Mức thu theo kế hoạch</dt><dd>{vnd(mode === 'PAY_AT_HOTEL' ? 0 : preview.data!.plannedAmount)}</dd></div><div><dt>Ghi nhận đã thu</dt><dd>{vnd(request.amountCollected)}</dd></div></dl>}
      <button className="btn primary" disabled={busy || !validSelection || mode !== 'PAY_AT_HOTEL' && !received}>{busy ? 'Đang xử lý…' : quoted ? 'Xác nhận tạo đơn tại quầy' : 'Kiểm tra báo giá'}</button>
    </form>
  </div>
}
