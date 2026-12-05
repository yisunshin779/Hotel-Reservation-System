import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ops } from '../../api/operations'
import { SupportThread } from '../../components/ReservationSupport'
import { State } from '../../components/OperationsUI'
import { useActor } from '../../lib/operations'

export default function LiveSupportPage() {
  const user = useActor(), [cursors, setCursors] = useState([0])
  const after = cursors[cursors.length - 1]
  const query = useQuery({ queryKey: ['operations', user.id, 'support-inbox', after], queryFn: () => Ops.inbox(after), refetchInterval: 15000 })
  return <div className="op-page"><header><h1>Yêu cầu hỗ trợ</h1><p>Phản hồi và theo dõi yêu cầu của khách trong chi nhánh.</p></header>
    <button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Làm mới hộp thư</button><State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
    <div className="admin-task-list">{query.data?.items.map(request => <SupportThread key={request.id + ':' + request.status} request={request} staff />)}</div>
    {query.data?.items.length === 0 && <div className="card">Chưa có yêu cầu trong trang này.</div>}
    <div className="op-actions"><button className="btn" disabled={cursors.length === 1 || query.isFetching} onClick={() => setCursors(cursors.slice(0, -1))}>← Trước</button>
    <button className="btn" disabled={!query.data?.hasMore || query.isFetching} onClick={() => setCursors([...cursors, query.data!.nextAfterId])}>Sau →</button></div>
  </div>
}
