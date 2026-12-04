import { useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { LiveApi } from '../api/backend'
import { Ops } from '../api/operations'
import type { CancelPreview, ChangeTarget, Detail } from '../api/operations'
import { ApiError } from '../api/client'
import DateField from './controls/DateField'
import SelectField from './controls/SelectField'
import { Result, State } from './OperationsUI'
import { useActor, useCommand } from '../lib/operations'
import { today, vnd } from '../lib'

export default function ReservationActions({ code, detail, staff = false }: { code: string; detail: Detail; staff?: boolean }) {
  const [panel, setPanel] = useState<'cancel' | 'change' | null>(null)
  const [message, setMessage] = useState('')
  const done = () => { setPanel(null); setMessage('Đã cập nhật đơn. Thông tin mới đang được tải lại.') }
  return <section className="card op-page"><h2>Quản lý đặt phòng</h2>
    <div className="op-actions">
      {detail.actions.includes('CHANGE') && <button className="btn" onClick={() => { setMessage(''); setPanel('change') }}>Đổi ngày / hạng phòng</button>}
      {detail.actions.includes('CANCEL') && <button className="btn" onClick={() => { setMessage(''); setPanel('cancel') }}>Xem phí và hủy đơn</button>}
      {!detail.actions.some(a => ['CANCEL', 'CHANGE'].includes(a)) && <p>Trạng thái hiện tại không cho phép đổi hoặc hủy đơn.</p>}
    </div>
    {message && <p className="op-success" role="status">{message}</p>}
    {panel === 'cancel' && <CancelForm code={code} staff={staff} close={() => setPanel(null)} done={done} />}
    {panel === 'change' && <ChangeForm code={code} detail={detail} staff={staff} close={() => setPanel(null)} done={done} />}
  </section>
}
function CancelForm({ code, staff, close, done }: { code: string; staff: boolean; close: () => void; done: () => void }) {
  const user = useActor()
  const quote = useQuery({ queryKey: ['operations', user.id, 'cancel-preview', code, staff], queryFn: () => staff ? Ops.staffCancellation(code) : Ops.cancellation(code), staleTime: 0, gcTime: 0, refetchOnWindowFocus: false, refetchOnReconnect: false })
  const [reason, setReason] = useState(''), [agreed, setAgreed] = useState(false)
  const command = useCommand((preview: CancelPreview) => Ops.cancel(code, preview, reason.trim(), staff), done)
  return <form className="op-form" onSubmit={event => { event.preventDefault(); if (quote.data && agreed && !quote.isFetching && !command.isPending) command.mutate(quote.data) }}>
    <h3>Xác nhận hủy đặt phòng</h3><State pending={quote.isPending} error={quote.error} retry={() => quote.refetch()} />
    {quote.data && <><dl className="op-money">
      <div><dt>Phí theo chính sách</dt><dd>{vnd(quote.data.amounts.fee)}</dd></div><div><dt>Giữ lại từ tiền đã thu</dt><dd>{vnd(quote.data.amounts.retained)}</dd></div>
      <div><dt>Tổng tiền được hoàn</dt><dd>{vnd(quote.data.amounts.refundTotal)}</dd></div><div><dt>Khoản hoàn phát sinh</dt><dd>{vnd(quote.data.amounts.newRefund)}</dd></div>
    </dl><p>Khoản hoàn tiền mặt sẽ chờ khách sạn xác nhận chi trả thực tế. Số tiền được kiểm tra lại khi xác nhận.</p></>}
    <fieldset disabled={command.isPending}><label>Lý do hủy (không bắt buộc)<textarea aria-label="Lý do hủy (không bắt buộc)" maxLength={500} rows={3} value={reason} onChange={e => setReason(e.target.value)} /></label>
      <label><span><input type="checkbox" checked={agreed} onChange={e => setAgreed(e.target.checked)} /> Tôi đã xem phí và đồng ý hủy đặt phòng này.</span></label>
    </fieldset><Result command={command} />
    <div className="op-actions"><button type="button" className="btn" disabled={command.isPending} onClick={close}>Giữ đơn</button><button className="btn primary" disabled={!quote.data || quote.isFetching || !agreed || command.isPending}>Xác nhận hủy đơn</button>
      <button type="button" className="btn" disabled={command.isPending || quote.isFetching} onClick={() => { setAgreed(false); quote.refetch() }}>Tính lại phí</button></div>
  </form>
}
function ChangeForm({ code, detail, staff, close, done }: { code: string; detail: Detail; staff: boolean; close: () => void; done: () => void }) {
  const user = useActor()
  const [target, setTarget] = useState<ChangeTarget>({ checkIn: detail.reservation.checkIn, checkOut: detail.reservation.checkOut, guestCount: detail.reservation.guestCount,
    items: detail.rooms.map(r => ({ roomTypeId: r.roomTypeId, quantity: r.quantity })) })
  const [searched, setSearched] = useState<ChangeTarget | null>(null)
  const options = useQuery({ queryKey: ['operations', user.id, 'change-types', code, searched], enabled: !!searched,
    queryFn: () => LiveApi.search({ ngayNhan: searched!.checkIn, ngayTra: searched!.checkOut, soNguoiLon: 1, soTreEm: 0, soLuongPhong: 1, chiNhanhId: detail.reservation.branchId }) })
  const preview = useMutation({ mutationFn: () => Ops.changePreview(code, target, staff) })
  const confirm = useCommand(() => Ops.change(code, preview.data!, staff), done)
  const quoted = preview.data && JSON.stringify(preview.data.target) === JSON.stringify(target)
  const busy = preview.isPending || confirm.isPending
  const types = new Map(detail.rooms.map(r => [r.roomTypeId, r.name]))
  for (const r of options.data ?? []) types.set(Number(r.id.slice(6)), r.tenLoaiPhong)
  return <form className="op-form" onSubmit={event => { event.preventDefault(); if (!busy) preview.mutate() }}>
    <h3>Thay đổi kỳ ở</h3><p>Chỉ chọn phòng trong cùng chi nhánh. Báo giá mới có thể thay đổi số tiền cần thu hoặc hoàn.</p>
    <fieldset disabled={busy}><div className="op-grid">
      <label>Ngày nhận mới<DateField required min={today()} value={target.checkIn} onChange={e => setTarget({ ...target, checkIn: e.target.value })} /></label>
      <label>Ngày trả mới<DateField required min={target.checkIn} value={target.checkOut} onChange={e => setTarget({ ...target, checkOut: e.target.value })} /></label>
      <label>Số khách<input required type="number" min={1} value={target.guestCount} onChange={e => setTarget({ ...target, guestCount: +e.target.value })} /></label>
    </div><button className="btn" type="button" disabled={options.isFetching || target.checkOut <= target.checkIn} onClick={() => { if (JSON.stringify(searched) === JSON.stringify(target)) options.refetch(); else setSearched(structuredClone(target)) }}>Tải hạng phòng có thể đổi</button>
    <State pending={options.isFetching} error={options.error} />
    {target.items.map((item, index) => <div className="op-grid" key={index}>
      <label>Hạng phòng {index + 1}<SelectField value={item.roomTypeId} onChange={e => setTarget({ ...target, items: target.items.map((r, i) => i === index ? { ...r, roomTypeId: +e.target.value } : r) })}>
        {[...types].map(([id, name]) => <option key={id} value={id}>{name}</option>)}</SelectField></label>
      <label>Số phòng<input type="number" required min={1} value={item.quantity} onChange={e => setTarget({ ...target, items: target.items.map((r, i) => i === index ? { ...r, quantity: +e.target.value } : r) })} /></label>
    </div>)}</fieldset>
    <State error={preview.error} /><Result command={confirm} />
    {quoted && <dl className="op-money"><div><dt>Tổng tiền mới</dt><dd>{vnd(preview.data!.total)}</dd></div><div><dt>Chênh lệch giá</dt><dd>{vnd(preview.data!.priceDifference)}</dd></div><div><dt>Còn phải thu</dt><dd>{vnd(preview.data!.balanceDue)}</dd></div><div><dt>Hoàn phát sinh</dt><dd>{vnd(preview.data!.refundNew)}</dd></div></dl>}
    <div className="op-actions"><button type="button" className="btn" disabled={busy} onClick={close}>Đóng</button>
      <button className="btn" disabled={busy || target.checkOut <= target.checkIn}>Xem báo giá mới</button>
      {quoted && <button className="btn primary" type="button" disabled={busy} onClick={() => confirm.mutate(undefined, { onError: error => { if (error instanceof ApiError && error.status && error.status < 500) preview.reset() } })}>Xác nhận thay đổi</button>}</div>
  </form>
}
