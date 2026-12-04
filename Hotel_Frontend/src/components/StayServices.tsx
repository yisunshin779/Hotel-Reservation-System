import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { get, post, put } from '../api/operations'
import { ApiError } from '../api/client'
import { Result, State } from './OperationsUI'
import { useActor, useCommand } from '../lib/operations'
import SelectField from './controls/SelectField'
import { vnd } from '../lib'
interface Offering { id: number; name: string; unit: string; price: number }
interface Usage { id: number; serviceName: string; quantity: number; unitPrice: number; note: string; usedAt: string; voidedAt: string | null }
export default function StayServices({ reservationId }: { reservationId: number }) {
  const user = useActor(), base = '/reservations/' + reservationId + '/services'
  const catalogue = useQuery({ queryKey: ['operations', user.id, 'usage-options', reservationId], queryFn: () => get<Offering[]>(base + '/catalogue') })
  const query = useQuery({ queryKey: ['operations', user.id, 'usage-list', reservationId], queryFn: () => get<Usage[]>(base) })
  const [service, setService] = useState(''), [quantity, setQuantity] = useState(1), [note, setNote] = useState(''), [uncertain, setUncertain] = useState(false)
  const add = useCommand(() => post(base, { serviceId: +service, quantity, note }), () => { setNote(''); setQuantity(1) })
  return <section className="card op-page"><h2>Dịch vụ phát sinh trong kỳ ở</h2><State pending={query.isPending} error={query.error || catalogue.error} retry={() => { query.refetch(); catalogue.refetch() }} />
    {query.data?.map(usage => <UsageCard key={usage.id + ':' + usage.quantity + ':' + usage.voidedAt} usage={usage} base={base} />)}
    {query.data?.length === 0 && <p>Chưa ghi nhận dịch vụ phát sinh.</p>}
    <form className="op-form" onSubmit={e => { e.preventDefault(); if (!add.isPending && !uncertain) add.mutate(undefined, { onError: error => { if (!(error instanceof ApiError) || !error.status || error.status >= 500) setUncertain(true) } }) }}>
      <fieldset disabled={add.isPending || uncertain}><label>Dịch vụ<SelectField required value={service} onChange={e => setService(e.target.value)}><option value="">Chọn dịch vụ</option>{catalogue.data?.map(s => <option key={s.id} value={s.id}>{s.name} · {vnd(s.price)}/{s.unit}</option>)}</SelectField></label>
      <label>Số lượng<input type="number" min={1} required value={quantity} onChange={e => setQuantity(+e.target.value)} /></label><label>Ghi chú<input value={note} onChange={e => setNote(e.target.value)} /></label></fieldset>
      <button className="btn primary" disabled={!service || add.isPending || uncertain}>Ghi nhận dịch vụ</button><Result command={add} message="Đã ghi nhận dịch vụ vào kỳ ở." />
      {uncertain && <><p>Chưa nhận được kết quả cuối cùng. Kiểm tra danh sách trước khi ghi nhận thêm.</p><button type="button" className="btn" disabled={query.isFetching} onClick={async () => { const result = await query.refetch(); if (!result.error) { add.reset(); setUncertain(false) } }}>Kiểm tra lại danh sách</button></>}
    </form>
  </section>
}
function UsageCard({ usage, base }: { usage: Usage; base: string }) {
  const [quantity, setQuantity] = useState(usage.quantity), [reason, setReason] = useState('')
  const update = useCommand(() => put(base + '/' + usage.id, { quantity, note: usage.note, usedAt: usage.usedAt, reason }))
  const remove = useCommand(() => post(base + '/' + usage.id + '/void', { reason }))
  const busy = update.isPending || remove.isPending
  return <article><h3>{usage.serviceName}</h3><p>{usage.quantity} × {vnd(usage.unitPrice)} {usage.voidedAt ? '· Đã hủy dòng dịch vụ' : ''}</p>
    {!usage.voidedAt && <details><summary>Sửa / hủy dòng dịch vụ</summary><form className="op-form" onSubmit={e => { e.preventDefault(); if (!busy) update.mutate(undefined) }}>
      <label>Số lượng mới<input type="number" min={1} required value={quantity} disabled={busy} onChange={e => setQuantity(+e.target.value)} /></label><label>Lý do điều chỉnh<input required value={reason} disabled={busy} onChange={e => setReason(e.target.value)} /></label>
      <div className="op-actions"><button className="btn" disabled={busy || !reason.trim()}>Lưu số lượng</button><button className="btn" type="button" disabled={busy || !reason.trim()} onClick={() => { if (confirm('Hủy dòng dịch vụ này khỏi hóa đơn?')) remove.mutate(undefined) }}>Hủy dòng dịch vụ</button></div><Result command={update} /><Result command={remove} /></form></details>}
  </article>
}
