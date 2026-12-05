import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ops } from '../api/operations'
import type { Support } from '../api/operations'
import SelectField from './controls/SelectField'
import { Badge, Result, State } from './OperationsUI'
import { useActor, useCommand } from '../lib/operations'

const TYPES: Record<string, string> = { SERVICE: 'Dịch vụ', PAYMENT: 'Thanh toán', ROOM: 'Phòng ở', OTHER: 'Khác' }
export default function ReservationSupport({ code }: { code: string }) {
  const user = useActor()
  const query = useQuery({ queryKey: ['operations', user.id, 'support', code], queryFn: () => Ops.support(code), refetchInterval: 15000 })
  const [draft, setDraft] = useState({ type: 'ROOM', title: '', content: '' })
  const create = useCommand(() => Ops.createSupport(code, draft), () => setDraft({ ...draft, title: '', content: '' }))
  return <section className="op-page"><div className="card"><h2>Gửi yêu cầu tới lễ tân</h2><p>Mã đơn: <strong>{code}</strong></p>
    <form className="op-form" onSubmit={e => { e.preventDefault(); if (!create.isPending) create.mutate(undefined) }}>
      <fieldset disabled={create.isPending}><label>Nhóm yêu cầu<SelectField value={draft.type} onChange={e => setDraft({ ...draft, type: e.target.value })}>{Object.entries(TYPES).map(([id, name]) => <option key={id} value={id}>{name}</option>)}</SelectField></label>
        <label>Tiêu đề<input required maxLength={180} value={draft.title} onChange={e => setDraft({ ...draft, title: e.target.value })} /></label>
        <label>Nội dung<textarea aria-label="Nội dung" required rows={4} value={draft.content} onChange={e => setDraft({ ...draft, content: e.target.value })} /></label>
      </fieldset><Result command={create} message="Đã gửi yêu cầu tới lễ tân." /><button className="btn primary" disabled={create.isPending || !draft.title.trim() || !draft.content.trim()}>Gửi yêu cầu</button></form></div>
    <div className="op-page"><h2>Yêu cầu và phản hồi</h2>
      <State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
      {query.data?.map(request => <SupportThread key={request.id + ':' + request.status} request={request} />)}
      {query.data?.length === 0 && <p>Chưa có yêu cầu hỗ trợ cho đơn này.</p>}
    </div>
  </section>
}
export function SupportThread({ request, staff = false }: { request: Support; staff?: boolean }) {
  const user = useActor()
  const [opened, setOpened] = useState(false), [message, setMessage] = useState(''), [reason, setReason] = useState('')
  const replies = useQuery({ queryKey: ['operations', user.id, 'support-replies', request.id, staff], queryFn: () => Ops.replies(request.id, staff), enabled: opened, refetchInterval: opened ? 15000 : false })
  const reply = useCommand(() => Ops.reply(request.id, message.trim()), () => setMessage(''))
  const close = useCommand(() => Ops.closeSupport(request.id))
  const reopen = useCommand(() => Ops.reopen(request.id, reason.trim()))
  const [openedAt] = useState(() => Date.now())
  const canReopen = request.resolvedAt && openedAt <= Date.parse(request.resolvedAt) + 7 * 86400000
  return <article className="card"><div className="op-actions"><Badge value={request.status} /><small>{TYPES[request.type]} · {new Date(request.createdAt).toLocaleString('vi-VN')}</small></div>
    <h3>{request.title}</h3>{staff && <p>Mã đơn: {request.reservationCode}</p>}<p className="op-note">{request.content}</p>
    <button className="btn" aria-expanded={opened} onClick={() => setOpened(!opened)}>{opened ? 'Thu gọn phản hồi' : 'Xem phản hồi'}</button>
    {opened && <div className="op-form"><State pending={replies.isPending} error={replies.error} retry={() => replies.refetch()} />
      {replies.data?.map(r => <div key={r.id}><small>{new Date(r.createdAt).toLocaleString('vi-VN')}</small><p className="op-note">{r.message}</p></div>)}
      {replies.data?.length === 0 && <p>Chưa có phản hồi từ lễ tân.</p>}
      {staff && request.status !== 'RESOLVED' && <form className="op-form" onSubmit={e => { e.preventDefault(); if (!reply.isPending) reply.mutate(undefined) }}>
        <label>Phản hồi khách<textarea aria-label="Phản hồi khách" required rows={3} value={message} disabled={reply.isPending || close.isPending} onChange={e => setMessage(e.target.value)} /></label>
        <Result command={reply} message="Đã gửi phản hồi." /><button className="btn primary" disabled={!message.trim() || reply.isPending || close.isPending}>Gửi phản hồi</button>
        <button className="btn" type="button" disabled={close.isPending || reply.isPending} onClick={() => { if (confirm('Xác nhận đã giải quyết yêu cầu này?')) close.mutate(undefined) }}>Đánh dấu đã giải quyết</button><Result command={close} /></form>}
      {!staff && request.status === 'RESOLVED' && canReopen && <form className="op-form" onSubmit={e => { e.preventDefault(); if (!reopen.isPending) reopen.mutate(undefined) }}>
        <label>Lý do cần hỗ trợ tiếp<textarea aria-label="Lý do cần hỗ trợ tiếp" required value={reason} disabled={reopen.isPending} onChange={e => setReason(e.target.value)} /></label><button className="btn" disabled={!reason.trim() || reopen.isPending}>Mở lại yêu cầu</button><Result command={reopen} /></form>}
    </div>}
  </article>
}
