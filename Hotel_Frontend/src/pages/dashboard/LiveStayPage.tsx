import { useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '../../api/client'
import { LiveApi } from '../../api/backend'
import { useAuth } from '../../store/auth'
import { vnd } from '../../lib'

interface AvailableRoom { roomId: number; roomNumber: string; roomTypeId: number; floor: number }
interface Bill { grossAmount: number; remainingAmount: number; refundAmount: number; paidAmount: number
  lines: { description: string; quantity: number; amount: number }[] }
export default function LiveStayPage() {
  const user = useAuth(s => s.user)
  const [draft, setDraft] = useState('')
  const [code, setCode] = useState('')
  return <><h1>Lễ tân · Tra cứu đơn</h1>
    <form className="card" onSubmit={e => { e.preventDefault(); setCode(draft.trim()) }}>
      <label>Mã đơn<input required value={draft} onChange={e => setDraft(e.target.value)} /></label><button className="btn primary">Tra cứu</button>
    </form>
    {code && <Stay key={user?.id + ':' + code} code={code} />}
  </>
}
export function Stay({ code }: { code: string }) {
  const user = useAuth(s => s.user)
  const client = useQueryClient()
  const key = ['stay-payment', user?.id, code]
  const q = useQuery({ queryKey: key, queryFn: () => LiveApi.payment(code) })
  const r = q.data
  const base = '/reservations/' + r?.reservationId
  const [guest, setGuest] = useState({ fullName: '', identificationInfo: '' })
  const [selected, setSelected] = useState<number[]>([])
  const obligation = useRef<{ amount: number; key: string } | null>(null)
  const [cashReceived, setCashReceived] = useState(false)
  const rooms = useMutation({
    mutationFn: async () => (await api.post<AvailableRoom[]>(base + '/checkin/identity', guest)).data,
    onSuccess: () => setSelected([]),
  })
  const checkin = useMutation({
    mutationFn: () => api.post(base + '/checkin', { roomIds: selected, guest }),
    onSuccess: () => Promise.all([client.invalidateQueries({ queryKey: key }), client.invalidateQueries({ queryKey: ['operations'] }), client.invalidateQueries({ queryKey: ['my-booking-history'] })]),
    onError: () => { rooms.reset(); setSelected([]) },
  })
  const billKey = ['stay-bill', user?.id, r?.reservationId]
  const bill = useQuery({ queryKey: billKey, queryFn: async () => (await api.get<Bill>(base + '/checkout/preview')).data,
    enabled: r?.reservationStatus === 'CHECKED_IN' })
  const settle = useMutation({
    mutationFn: async () => {
      const amount = bill.data?.remainingAmount
      if (!amount || amount <= 0 || !cashReceived) throw new Error('Xác nhận đã nhận đủ tiền mặt trước khi ghi nhận.')
      if (!obligation.current || obligation.current.amount !== amount) obligation.current = { amount, key: crypto.randomUUID() }
      return api.post(base + '/checkout/payment', { amount, method: 'CASH', obligationKey: obligation.current.key })
    },
    onSuccess: () => { setCashReceived(false); return client.invalidateQueries({ queryKey: billKey }) },
  })
  const checkout = useMutation({ mutationFn: () => api.post(base + '/checkout'),
    onSuccess: () => Promise.all([client.invalidateQueries({ queryKey: key }), client.invalidateQueries({ queryKey: ['operations'] }), client.invalidateQueries({ queryKey: ['my-booking-history'] })]) })
  const invoice = useMutation({
    mutationFn: async () => (await api.get(base + '/checkout/invoice/export', { responseType: 'blob' })).data as Blob,
    onSuccess: blob => {
      const url = URL.createObjectURL(blob); const a = document.createElement('a')
      a.href = url; a.download = 'hoa-don-' + r!.code + '.html'; document.body.appendChild(a); a.click(); a.remove()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    },
  })
  const error = q.error ?? rooms.error ?? checkin.error ?? bill.error ?? settle.error ?? checkout.error ?? invoice.error
  return <div className="card">
    {q.isLoading && <p>Đang tra cứu...</p>}
    {error && <p className="err" role="alert">{error.message}</p>}
    {r && <><h2>{r.code}</h2><p>Trạng thái: {r.reservationStatus} · Tổng tiền: {vnd(r.totalAmount)} · Đã trả: {vnd(r.paidAmount)}</p>
      <button className="btn" onClick={() => { q.refetch(); if (r.reservationStatus === 'CHECKED_IN') bill.refetch() }}>Làm mới</button>
      {r.reservationStatus === 'CONFIRMED' && <>
        <h3>Nhận phòng</h3>
        <label>Họ tên khách<input maxLength={160} value={guest.fullName} onChange={e => { setGuest({ ...guest, fullName: e.target.value }); rooms.reset(); setSelected([]) }} /></label>
        <label>CCCD/Hộ chiếu<input maxLength={80} value={guest.identificationInfo} onChange={e => { setGuest({ ...guest, identificationInfo: e.target.value }); rooms.reset(); setSelected([]) }} /></label>
        <button className="btn" disabled={rooms.isPending || !guest.fullName.trim() || !guest.identificationInfo.trim()} onClick={() => rooms.mutate()}>Xác minh và xem phòng có thể nhận</button>
        {rooms.data?.map(room => <label key={room.roomId}>
          <input style={{ width: 'auto' }} type="checkbox" checked={selected.includes(room.roomId)}
            onChange={e => setSelected(e.target.checked ? [...selected, room.roomId] : selected.filter(id => id !== room.roomId))} />
          Phòng {room.roomNumber} · Tầng {room.floor} · Loại {room.roomTypeId}
        </label>)}
        {rooms.isSuccess && !rooms.data?.length && <p>Chưa có phòng phù hợp để nhận.</p>}
        <button className="btn primary" disabled={!selected.length || checkin.isPending || rooms.isPending} onClick={() => checkin.mutate()}>Xác nhận nhận phòng</button>
      </>}
      {r.reservationStatus === 'CHECKED_IN' && <>
        <h3>Trả phòng</h3>{bill.isFetching && <p>Đang tính hóa đơn...</p>}
        {bill.data && <><div className="wrap"><table><thead><tr><th>Nội dung</th><th>Số lượng</th><th>Thành tiền</th></tr></thead>
          <tbody>{bill.data.lines.map((line, i) => <tr key={i}><td>{line.description}</td><td>{line.quantity}</td><td>{vnd(line.amount)}</td></tr>)}</tbody></table></div>
          <p>Tổng hóa đơn: {vnd(bill.data.grossAmount)} · Cần thu: {vnd(bill.data.remainingAmount)} · Cần hoàn: {vnd(bill.data.refundAmount)}</p>
          {bill.data.remainingAmount > 0 && <><label><input style={{ width: 'auto' }} type="checkbox" checked={cashReceived} onChange={e => setCashReceived(e.target.checked)} /> Đã nhận đủ {vnd(bill.data.remainingAmount)} tiền mặt</label>
            <button className="btn" disabled={!cashReceived || settle.isPending || bill.isFetching} onClick={() => settle.mutate()}>Ghi nhận tiền mặt</button></>}
          {bill.data.refundAmount > 0 && <div className="op-actions" style={{ flexWrap: 'wrap', margin: '8px 0' }}><p style={{ margin: 0 }}>Đơn đang dư <b>{vnd(bill.data.refundAmount)}</b> cần hoàn trả theo giao dịch gốc trước khi đóng hóa đơn.</p><Link className="btn" to={'/dashboard/refunds?code=' + encodeURIComponent(r.code)}>Xử lý hoàn tiền dư ({vnd(bill.data.refundAmount)})</Link></div>}
          <button className="btn primary" disabled={checkout.isPending || settle.isPending || bill.isFetching || bill.data.remainingAmount > 0 || bill.data.refundAmount > 0}
            onClick={() => { if (confirm('Xác nhận khách trả phòng và đóng hóa đơn?')) checkout.mutate() }}>Xác nhận trả phòng</button>
        </>}
      </>}
      {r.reservationStatus === 'CHECKED_OUT' && <button className="btn primary" disabled={invoice.isPending} onClick={() => invoice.mutate()}>Tải hóa đơn</button>}
    </>}
  </div>
}
