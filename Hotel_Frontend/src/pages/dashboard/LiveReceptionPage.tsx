import AdminRecordsTable from '../../components/AdminRecordsTable'
import StayServices from '../../components/StayServices'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Ops, post } from '../../api/operations'
import type { StaffDetail } from '../../api/operations'
import { RoleRequestsApi } from '../../api/hotel'
import { Badge, Pager, Result, State } from '../../components/OperationsUI'
import { STATUS, useActor, useCommand } from '../../lib/operations'
import ReservationActions from '../../components/ReservationActions'
import DateField from '../../components/controls/DateField'
import SelectField from '../../components/controls/SelectField'
import { Stay } from './LiveStayPage'
import { vnd } from '../../lib'
import './LiveReceptionPage.css'

export default function LiveReceptionPage() {
  const user = useActor(), [params, setParams] = useSearchParams()
  const selected = params.get('code') || ''
  const [form, setForm] = useState({ code: '', name: '', phone: '', status: '', checkInFrom: '', checkInTo: '', branchId: '' })
  const [filter, setFilter] = useState({ ...form, page: 1 })
  const isAdmin = user.role === 'admin'
  const query = useQuery({ queryKey: ['operations', user.id, 'reception-list', filter], queryFn: () => Ops.staffList(Object.fromEntries(Object.entries(filter).filter(([, value]) => value !== ''))), enabled: !isAdmin || !!filter.branchId })
  const branches = useQuery({ queryKey: ['registration-branches'], queryFn: RoleRequestsApi.branches, enabled: isAdmin })
  const activeBranch = branches.data?.find(branch => String(branch.id) === filter.branchId)
  const chooseBranch = (branchId: string) => {
    const next = { code: '', name: '', phone: '', status: '', checkInFrom: '', checkInTo: '', branchId }
    setForm(next)
    setFilter({ ...next, page: 1 })
    if (selected) setParams({})
  }
  return <div className="op-page"><header><h1>Đơn đặt phòng</h1><p>Tìm khách, chọn đơn và xử lý lưu trú trong cùng một nơi.</p><div className="op-actions">{user.role === 'receptionist' && <Link className="btn primary" to="/dashboard/walk-in">Đặt phòng tại quầy</Link>}<Link className="btn" to="/dashboard/refunds">Khoản hoàn chờ chi trả</Link></div></header>
    {isAdmin && <section className="reservation-branches" aria-label="Chọn chi nhánh xem đơn">
      <div className="reservation-branches-heading"><h2>Đơn theo chi nhánh</h2><p>Chọn một chi nhánh để xem và tìm đơn đặt phòng.</p></div>
      <State pending={branches.isPending} error={branches.error} retry={() => branches.refetch()} />
      {branches.isSuccess && branches.data.length === 0 && <p>Chưa có chi nhánh nào.</p>}
      <div className="reservation-branch-list">{branches.data?.map(branch => {
        const open = filter.branchId === String(branch.id)
        return <button key={branch.id} type="button" className={'reservation-branch ' + (open ? 'active' : '')}
          aria-expanded={open} aria-controls={open ? "reservation-branch-orders" : undefined} onClick={() => chooseBranch(open ? '' : String(branch.id))}>
          <span><b>{branch.name}</b><small>{branch.city}</small></span><span aria-hidden="true">{open ? 'Thu gọn ↑' : 'Xem đơn →'}</span>
        </button>
      })}</div>
    </section>}
    {(!isAdmin || !!filter.branchId) && <section id="reservation-branch-orders" className="reservation-branch-orders" aria-label={isAdmin ? 'Đơn của ' + (activeBranch?.name ?? 'chi nhánh đã chọn') : 'Đơn đặt phòng'}>
    {isAdmin && <div className="reservation-selected-branch"><div><span>ĐANG XEM</span><h2>{activeBranch?.name ?? 'Chi nhánh đã chọn'}</h2></div><button type="button" className="btn" onClick={() => chooseBranch('')}>Đóng danh sách</button></div>}
    <form className="card op-form" onSubmit={e => { e.preventDefault(); const next = { ...form, branchId: isAdmin ? filter.branchId : '', page: 1 }; if (JSON.stringify(filter) === JSON.stringify(next)) query.refetch(); else setFilter(next) }}>
      <div className="op-grid"><label>Mã đơn<input value={form.code} onChange={e => setForm({ ...form, code: e.target.value })} /></label>
      <label>Tên khách<input value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} /></label>
      <label>Điện thoại<input value={form.phone} onChange={e => setForm({ ...form, phone: e.target.value })} /></label>
      <label>Trạng thái<SelectField value={form.status} onChange={e => setForm({ ...form, status: e.target.value })}><option value="">Tất cả</option>{['PENDING_PAYMENT', 'CONFIRMED', 'CHECKED_IN', 'CHECKED_OUT', 'CANCELLED', 'NO_SHOW'].map(s => <option key={s} value={s}>{STATUS[s]}</option>)}</SelectField></label>
      <label>Nhận từ ngày<DateField value={form.checkInFrom} onChange={e => setForm({ ...form, checkInFrom: e.target.value })} /></label>
      <label>Nhận đến ngày<DateField min={form.checkInFrom} value={form.checkInTo} onChange={e => setForm({ ...form, checkInTo: e.target.value })} /></label>
      </div>
      <button className="btn primary" disabled={query.isFetching}>Tìm đơn</button>
    </form><State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
    <AdminRecordsTable label="Danh sách đơn đặt phòng" headings={['Khách / Mã đơn', 'Chi nhánh & hạng phòng', 'Kỳ ở', 'Tổng tiền', 'Trạng thái', 'Thao tác']} count={query.data?.items.length} empty="Không có đơn phù hợp bộ lọc.">
      {query.data?.items.map(item => <tr key={item.reservation.code}><td><b>{item.guest?.fullName || item.customer.fullName}</b><p className="op-note">{item.reservation.code}</p></td><td>{item.reservation.branchName}<p>{item.roomTypes.map(t => t.name + ' × ' + t.quantity).join(', ')}</p></td><td>{item.reservation.checkIn.split('-').reverse().join('/')}<small>đến {item.reservation.checkOut.split('-').reverse().join('/')}</small></td><td>{vnd(item.reservation.totalAmount)}</td><td><Badge value={item.reservation.status} /></td><td><button className="btn" onClick={() => setParams({ code: item.reservation.code })}>Mở đơn</button></td></tr>)}
    </AdminRecordsTable>
    {query.data && <Pager page={filter.page} size={query.data.pageSize} total={query.data.total} busy={query.isFetching} onPage={page => setFilter({ ...filter, page })} />}
    </section>}
    {selected && <StaffReservation key={selected} code={selected} />}
  </div>
}
function StaffReservation({ code }: { code: string }) {
  const user = useActor()
  const query = useQuery({ queryKey: ['operations', user.id, 'staff-detail', code], queryFn: () => Ops.staffDetail(code) })
  const data = query.data, d = data?.detail
  return <section className="op-page"><div className="op-actions"><h2>Chi tiết đơn</h2><button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Làm mới đơn</button></div><State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
    {data && d && <><section className="card"><Badge value={d.reservation.status} /><h3>{d.guest.fullName}</h3><p className="op-note">{code}</p><p>{d.guest.phone} · {d.guest.email || 'Không có email'}</p><p>{d.reservation.branchName} · {d.reservation.checkIn} → {d.reservation.checkOut}</p>
      <p>{d.rooms.map(r => r.name + ' × ' + r.quantity).join(', ')}</p><p className="op-note">{d.specialRequests}</p>
      <dl className="op-money"><div><dt>Tổng tiền</dt><dd>{vnd(d.reservation.totalAmount)}</dd></div><div><dt>Đã thu</dt><dd>{vnd(d.reservation.paidAmount)}</dd></div><div><dt>Đã hoàn</dt><dd>{vnd(d.reservation.refundedAmount)}</dd></div></dl>
      <p>Phòng đã gán: {d.assignments.filter(a => !a.releasedAt).map(a => a.roomNumber).join(', ') || 'Chưa gán'}</p>
      {d.payments.map(p => <p key={p.id}>Giao dịch #{p.id} · {p.method} · {p.status} · {vnd(p.amount)}</p>)}
      {d.refunds.map(r => {
        const payMethod = d.payments.find(p => p.id === r.paymentId)?.method || 'CASH'
        return <div key={r.id + ':' + r.status} className="op-actions" style={{ marginTop: 6, justifyContent: 'space-between', flexWrap: 'wrap' }}>
          <span>Hoàn #{r.id} · {payMethod} · {STATUS[r.status] ?? r.status} · <b>{vnd(r.amount)}</b>{r.reason ? ' · ' + r.reason : ''}</span>
          {r.status === 'PENDING' && payMethod === 'CASH' && <InlineCashConfirm reservationId={d.reservation.reservationId} refundId={r.id} code={code} amount={r.amount} />}
        </div>
      })}
      <div className="op-actions" style={{ marginTop: 10 }}>
        <Link className="btn" to={'/dashboard/refunds?code=' + encodeURIComponent(code)}>Kiểm tra / Hoàn tiền mặt đơn này</Link>
      </div>
    </section>
    {!data.readOnly && <EditContact key={data.version} code={code} data={data} />}
    {data.collection && <CounterCollection key={data.version + ':' + d.reservation.paidAmount + ':' + d.refunds.length} code={code} options={data.collection} />}
    <ReservationActions code={code} detail={d} staff />
    {d.reservation.status === 'NO_SHOW' && <Restore code={code} />}
    {d.reservation.status === 'CHECKED_IN' && user.role === 'receptionist' && <StayServices reservationId={d.reservation.reservationId} />}
    {user.role === 'receptionist' && <Stay code={code} />}
    </>}
  </section>
}
function EditContact({ code, data }: { code: string; data: StaffDetail }) {
  const [guest, setGuest] = useState({ fullName: data.detail.guest.fullName, phone: data.detail.guest.phone || '', email: data.detail.guest.email || '' })
  const [note, setNote] = useState(data.detail.specialRequests || '')
  const contact = useCommand(() => Ops.contact(code, data.version, guest))
  const notes = useCommand(() => Ops.notes(code, data.version, note))
  const busy = contact.isPending || notes.isPending
  return <details className="card"><summary>Chỉnh sửa liên hệ và ghi chú</summary><div className="op-split">
    <form className="op-form" onSubmit={e => { e.preventDefault(); if (!busy) contact.mutate(undefined) }}><fieldset disabled={busy}>
      <label>Người ở<input required maxLength={160} value={guest.fullName} onChange={e => setGuest({ ...guest, fullName: e.target.value })} /></label><label>Email liên hệ<input type="email" maxLength={254} value={guest.email} onChange={e => setGuest({ ...guest, email: e.target.value })} /></label><label>Điện thoại liên hệ<input required maxLength={25} value={guest.phone} onChange={e => setGuest({ ...guest, phone: e.target.value })} /></label></fieldset>
      <button className="btn" disabled={busy}>Lưu liên hệ</button><Result command={contact} /></form>
    <form className="op-form" onSubmit={e => { e.preventDefault(); if (!busy) notes.mutate(undefined) }}><label>Yêu cầu / ghi chú<textarea aria-label="Yêu cầu / ghi chú" rows={5} maxLength={1000} value={note} disabled={busy} onChange={e => setNote(e.target.value)} /></label><button className="btn" disabled={busy}>Lưu ghi chú</button><Result command={notes} /></form>
  </div></details>
}
function CounterCollection({ code, options }: { code: string; options: NonNullable<StaffDetail['collection']> }) {
  const [amount, setAmount] = useState(options.maximumAmount), [received, setReceived] = useState(false)
  const [businessKey] = useState(() => 'counter:' + crypto.randomUUID())
  const command = useCommand(() => post('/v1/reception/reservations/' + encodeURIComponent(code) + '/payments', { amount, method: 'CASH', businessKey, received, independentObligation: true }))
  return <details className="card"><summary>Ghi nhận tiền mặt tại quầy</summary><form className="op-form" onSubmit={e => { e.preventDefault(); if (received && !command.isPending && !command.isSuccess) command.mutate(undefined) }}>
    <p>Khoảng có thể thu: {vnd(options.minimumAmount)} – {vnd(options.maximumAmount)}. Chỉ ghi nhận khi đã nhận tiền thực tế.</p>
    <fieldset disabled={command.isPending || command.isSuccess}><label>Số tiền đã nhận<input type="number" required min={options.minimumAmount} max={options.maximumAmount} step="0.01" value={amount} onChange={e => setAmount(+e.target.value)} /></label>
    <label><span><input type="checkbox" checked={received} onChange={e => setReceived(e.target.checked)} /> Đã nhận đủ {vnd(amount)} tiền mặt từ khách</span></label></fieldset>
    <button className="btn primary" disabled={!received || command.isPending || command.isSuccess}>Ghi nhận tiền đã thu</button><Result command={command} message="Đã ghi nhận tiền mặt." /></form></details>
}
function InlineCashConfirm({ reservationId, refundId, code, amount }: { reservationId: number; refundId: number; code: string; amount: number }) {
  const [returned, setReturned] = useState(false)
  const command = useCommand(() => Ops.confirmCashRefund(reservationId, refundId))
  return <form className="op-actions" onSubmit={e => { e.preventDefault(); if (returned && !command.isPending && !command.isSuccess && confirm('Xác nhận đã trả đủ ' + vnd(amount) + ' tiền mặt cho khách (đơn ' + code + ')?')) command.mutate(undefined) }}>
    <label style={{ margin: 0 }}><span><input type="checkbox" checked={returned} disabled={command.isPending || command.isSuccess} onChange={e => setReturned(e.target.checked)} /> Đã trả tiền mặt</span></label>
    <button className="btn primary" disabled={!returned || command.isPending || command.isSuccess}>Xác nhận hoàn</button>
    <Result command={command} message="Đã hoàn tiền mặt." />
  </form>
}
function Restore({ code }: { code: string }) {
  const [reason, setReason] = useState('')
  const command = useCommand(() => post('/v1/reception/reservations/' + encodeURIComponent(code) + '/no-show/restore', { reason }))
  return <form className="card op-form" onSubmit={e => { e.preventDefault(); if (!command.isPending && confirm('Khôi phục đơn không đến này?')) command.mutate(undefined) }}><h3>Khôi phục đơn không đến</h3><label>Lý do khôi phục<textarea aria-label="Lý do khôi phục" required value={reason} disabled={command.isPending} onChange={e => setReason(e.target.value)} /></label><button className="btn" disabled={!reason.trim() || command.isPending}>Khôi phục đơn</button><Result command={command} /></form>
}
