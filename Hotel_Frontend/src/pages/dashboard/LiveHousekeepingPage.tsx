import { ReportRoomIssue } from '../../components/RoomIssues'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { LiveApi } from '../../api/backend'
import { useAuth } from '../../store/auth'

export default function LiveHousekeepingPage() {
  const user = useAuth(s => s.user)
  const client = useQueryClient()
  const key = ['live-housekeeping', user?.id]
  const q = useQuery({ queryKey: key, queryFn: LiveApi.rooms, refetchInterval: 5000 })
  const update = useMutation({ mutationFn: LiveApi.clean, onSettled: () => client.invalidateQueries({ queryKey: key }) })
  const queue = q.data?.filter(r => r.cleaningStatus !== 'READY') ?? []
  return <div className="op-page"><h1>Công việc dọn phòng</h1>
    <p className="mut">Phòng thuộc chi nhánh được phân công. Tự cập nhật mỗi 5 giây.</p>
    {q.isLoading && <p>Đang tải phòng...</p>}
    {q.error && <p className="err">{q.error.message}</p>}
    {update.error && <p className="err">{update.error.message} Danh sách đã được tải lại; hãy kiểm tra trạng thái trước khi thử tiếp.</p>}
    {q.isSuccess && !queue.length && <div className="card">Không còn phòng chờ dọn.</div>}
    <div className="house-queue">{queue.map(r => <article className={'house-card ' + r.cleaningStatus.toLowerCase()} key={r.roomId}>
      <div className="house-room-id"><span>Phòng</span><b>{r.roomNumber}</b></div>
      <div className="house-room-meta"><b>Tầng {r.floor}</b><span>{r.cleaningStatus === 'DIRTY' ? 'Cần dọn' : 'Đang dọn'}</span></div>
      {r.occupancy !== 'VACANT' && <span>Phòng chưa trống</span>}
      {r.maintained && <p>Phòng đang bảo trì</p>}
      {user?.role === 'housekeeping' && <button className="btn primary" disabled={update.isPending || q.isFetching || r.occupancy !== 'VACANT' || r.maintained}
        onClick={() => update.mutate(r)}>{r.cleaningStatus === 'DIRTY' ? 'Nhận dọn phòng' : 'Hoàn tất · Sẵn sàng'}</button>}
      {user?.role === 'housekeeping' && r.cleaningStatus === 'CLEANING' && r.occupancy === 'VACANT' && !r.maintained && <ReportRoomIssue roomId={r.roomId} />}
    </article>)}</div>
  </div>
}
