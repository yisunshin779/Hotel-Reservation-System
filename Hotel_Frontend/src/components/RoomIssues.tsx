import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { get, post } from '../api/operations'
import { Result, State } from './OperationsUI'
import { useActor, useCommand } from '../lib/operations'

export function ReportRoomIssue({ roomId }: { roomId: number }) {
  const [note, setNote] = useState('')
  const command = useCommand(() => post('/v1/housekeeping/rooms/' + roomId + '/issues', { note }), () => setNote(''))
  return <details><summary>Báo sự cố khi dọn phòng</summary><form className="op-form" onSubmit={e => { e.preventDefault(); if (!command.isPending) command.mutate(undefined) }}><label>Mô tả sự cố<textarea required disabled={command.isPending} value={note} onChange={e => setNote(e.target.value)} /></label><button className="btn" disabled={!note.trim() || command.isPending}>Gửi báo cáo sự cố</button><Result command={command} message="Đã báo sự cố tới lễ tân." /></form></details>
}
interface Issue { id: number; roomId: number; roomNumber: string; floor: number; note: string; reportedAt: string }
export function RoomIssueInbox({ onRoom }: { onRoom: (id: number) => void }) {
  const user = useActor(), [cursors, setCursors] = useState([0])
  const after = cursors[cursors.length - 1]
  const query = useQuery({ queryKey: ['operations', user.id, 'room-issues', after], queryFn: () => get<{ items: Issue[]; nextAfterId: number; hasMore: boolean }>('/v1/reception/room-issues', { afterId: after, limit: 25 }), refetchInterval: 15000 })
  return <section className="card op-page"><h2>Sự cố do nhân viên dọn phòng báo</h2><State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
    {query.data?.items.map(issue => <article key={issue.id}><h3>Phòng {issue.roomNumber} · Tầng {issue.floor}</h3><p className="op-note">{issue.note}</p><small>{new Date(issue.reportedAt).toLocaleString('vi-VN')}</small><div><button className="btn" onClick={() => onRoom(issue.roomId)}>Kiểm tra phòng & bảo trì</button></div></article>)}
    {query.data?.items.length === 0 && <p>Chưa có báo cáo sự cố trong trang này.</p>}
    <div className="op-actions"><button className="btn" disabled={cursors.length === 1 || query.isFetching} onClick={() => setCursors(cursors.slice(0, -1))}>← Trước</button><button className="btn" disabled={!query.data?.hasMore || query.isFetching} onClick={() => setCursors([...cursors, query.data!.nextAfterId])}>Sau →</button></div>
  </section>
}
