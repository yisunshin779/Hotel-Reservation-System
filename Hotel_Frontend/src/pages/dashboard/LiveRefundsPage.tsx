import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { get, post } from '../../api/operations'
import type { Page } from '../../api/operations'
import { Pager, Result, State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'
import { vnd } from '../../lib'

interface Task { refundId: number; reservationId: number; code: string; amount: number; requestedAt: string }
export default function LiveRefundsPage() {
  const user = useActor(), [page, setPage] = useState(1)
  const query = useQuery({ queryKey: ['operations', user.id, 'cash-refunds', page], queryFn: () => get<Page<Task>>('/v1/reception/refunds', { page }) })
  return <div className="op-page"><h1>Hoàn tiền mặt chờ chi trả</h1><p>Chỉ xác nhận sau khi đã trả tiền thực tế cho khách.</p><State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
    <button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Làm mới</button>
    <div className="admin-task-list">{query.data?.items.map(task => <RefundTask key={task.refundId} task={task} />)}</div>{query.data?.items.length === 0 && <div className="card">Không có khoản hoàn tiền mặt đang chờ.</div>}
    {query.data && <Pager page={page} size={query.data.pageSize} total={query.data.total} busy={query.isFetching} onPage={setPage} />}
  </div>
}
function RefundTask({ task }: { task: Task }) {
  const [returned, setReturned] = useState(false)
  const command = useCommand(() => post('/reservations/' + task.reservationId + '/refunds/' + task.refundId + '/confirm-cash', { cashReturned: true }))
  return <form className="card op-form admin-record-row" onSubmit={e => { e.preventDefault(); if (returned && !command.isPending && !command.isSuccess && confirm('Xác nhận đã trả ' + vnd(task.amount) + ' cho khách?')) command.mutate(undefined) }}>
    <Link to={'/dashboard/reservations?code=' + encodeURIComponent(task.code)}>{task.code}</Link><h2>{vnd(task.amount)}</h2>
    <label><span><input type="checkbox" checked={returned} disabled={command.isPending || command.isSuccess} onChange={e => setReturned(e.target.checked)} /> Đã chi trả đủ tiền mặt cho khách</span></label>
    <button className="btn primary" disabled={!returned || command.isPending || command.isSuccess}>Xác nhận đã hoàn tiền</button><Result command={command} message="Đã ghi nhận chi trả tiền mặt." /></form>
}
