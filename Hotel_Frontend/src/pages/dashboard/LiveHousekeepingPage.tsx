import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ReportRoomIssue } from '../../components/RoomIssues'
import SelectField from '../../components/controls/SelectField'
import { LiveApi } from '../../api/backend'
import type { CleaningRoom } from '../../api/backend'
import { useAuth } from '../../store/auth'

export default function LiveHousekeepingPage() {
  const user = useAuth(s => s.user)
  const reception = user?.role === 'receptionist'
  const client = useQueryClient()
  const [choices, setChoices] = useState<Record<number, number>>({})
  const [newRoomId, setNewRoomId] = useState(0)
  const [newWorkerId, setNewWorkerId] = useState(0)
  const [completedRoom, setCompletedRoom] = useState('')
  const rooms = useQuery({ queryKey: ['live-housekeeping', user?.id], queryFn: LiveApi.rooms, enabled: reception, refetchInterval: 5000 })
  const assignments = useQuery({ queryKey: ['housekeeping-assignments', user?.id], queryFn: LiveApi.housekeepingAssignments, refetchInterval: 5000 })
  const workers = useQuery({ queryKey: ['housekeeping-workers', user?.id], queryFn: LiveApi.housekeepingWorkers, enabled: reception })
  const refresh = () => {
    void client.invalidateQueries({ queryKey: ['live-housekeeping'] })
    void client.invalidateQueries({ queryKey: ['housekeeping-assignments'] })
  }
  const assign = useMutation({ mutationFn: ({ room, workerId }: { room: CleaningRoom; workerId: number }) => LiveApi.assignHousekeepingRoom(room, workerId), onSuccess: refresh, onError: refresh })
  const update = useMutation({ mutationFn: LiveApi.clean, onSuccess: (_, room) => { if (room.cleaningStatus === 'CLEANING') setCompletedRoom(room.roomNumber) }, onSettled: refresh })
  const assignedByRoom = new Map(assignments.data?.map(task => [task.roomId, task]) ?? [])
  const queue = rooms.data?.filter(room => room.cleaningStatus !== 'READY') ?? []
  const readyRooms = rooms.data?.filter(room => room.cleaningStatus === 'READY' && room.occupancy === 'VACANT' && !room.maintained) ?? []
  const newRoom = readyRooms.find(room => room.roomId === newRoomId)

  return <div className="op-page"><header><h1>Công việc dọn phòng</h1>
    <p className="mut">{reception ? 'Phân công phòng cần dọn cho nhân viên trong chi nhánh.' : 'Danh sách phòng lễ tân đã giao cho bạn.'} Tự cập nhật mỗi 5 giây.</p></header>
    {completedRoom && <p role="status" className="op-success">Đã báo hoàn tất phòng {completedRoom}. Phòng hiện sẵn sàng.</p>}
    {(rooms.isLoading || assignments.isLoading || workers.isLoading) && <p role="status">Đang tải công việc...</p>}
    {(rooms.error || assignments.error || workers.error) && <p className="err" role="alert">{rooms.error?.message || assignments.error?.message || workers.error?.message}</p>}
    {(assign.error || update.error) && <p className="err" role="alert">{assign.error?.message || update.error?.message} Danh sách đang được tải lại.</p>}

    {reception ? <>
      <section className="card op-page"><h2>Giao phòng dọn bổ sung</h2>
        <p className="mut">Chọn phòng trống và nhân viên. Phòng sẽ chuyển sang cần dọn cho tới khi nhân viên báo hoàn tất.</p>
        <div className="house-assignment-controls">
          <SelectField aria-label="Phòng cần dọn bổ sung" value={newRoomId || ''} onChange={event => setNewRoomId(Number(event.target.value))}>
            <option value="">Chọn phòng trống</option>{readyRooms.map(room => <option key={room.roomId} value={room.roomId}>Phòng {room.roomNumber} · Tầng {room.floor}</option>)}
          </SelectField>
          <SelectField aria-label="Nhân viên nhận việc dọn bổ sung" value={newWorkerId || ''} onChange={event => setNewWorkerId(Number(event.target.value))}>
            <option value="">Chọn nhân viên</option>{workers.data?.map(worker => <option key={worker.id} value={worker.id}>{worker.name}</option>)}
          </SelectField>
          <button className="btn primary" disabled={!newRoom || !newWorkerId || assign.isPending || rooms.isFetching} onClick={() => { if (newRoom) assign.mutate({ room: newRoom, workerId: newWorkerId }, { onSuccess: () => setNewRoomId(0) }) }}>Giao phòng</button>
        </div>
      </section>
      <h2>Phòng cần phân công</h2>
      {rooms.isSuccess && !queue.length && <div className="card">Hiện chưa có phòng bẩn chờ phân công. Phòng vừa trả sẽ tự xuất hiện tại đây.</div>}
      {rooms.isSuccess && queue.length > 0 && <div className="house-queue">{queue.map(room => {
        const task = assignedByRoom.get(room.roomId)
        const chosen = choices[room.roomId] ?? task?.assigneeId ?? 0
        return <article className="house-card" key={room.roomId}>
          <div className="house-room-id"><span>Phòng</span><b>{room.roomNumber}</b></div>
          <div className="house-room-meta"><b>Tầng {room.floor}</b><span>{room.cleaningStatus === 'DIRTY' ? 'Cần dọn' : 'Đang dọn'}</span></div>
          <div className="house-room-meta"><b>{task ? task.assigneeName : 'Chưa phân công'}</b><span>{room.occupancy !== 'VACANT' ? 'Phòng chưa trống' : room.maintained ? 'Đang bảo trì' : task?.startedAt ? 'Đã bắt đầu dọn' : 'Chờ nhận việc'}</span></div>
          {room.cleaningStatus === 'DIRTY' && room.occupancy === 'VACANT' && !room.maintained && <div className="house-assignment-controls">
            <SelectField aria-label={'Nhân viên dọn phòng ' + room.roomNumber} value={chosen || ''} onChange={event => setChoices({ ...choices, [room.roomId]: Number(event.target.value) })}>
              <option value="">Chọn nhân viên</option>{workers.data?.map(worker => <option value={worker.id} key={worker.id}>{worker.name}</option>)}
            </SelectField>
            <button className="btn primary" disabled={!chosen || chosen === task?.assigneeId || assign.isPending || rooms.isFetching || assignments.isFetching} onClick={() => assign.mutate({ room, workerId: chosen })}>{task ? 'Đổi người' : 'Giao việc'}</button>
          </div>}
        </article>
      })}</div>}
      {workers.isSuccess && !workers.data.length && <p>Chi nhánh chưa có nhân viên dọn phòng đang hoạt động để phân công.</p>}
    </> : <>
      <h2>Phòng được giao cho tôi</h2>
      {assignments.isSuccess && !assignments.data.length && <div className="card">Bạn chưa được giao phòng cần dọn. Khi lễ tân phân công, phòng sẽ hiện tại đây.</div>}
      {assignments.isSuccess && !!assignments.data.length && <div className="house-queue">{assignments.data.map(task => <article className="house-card" key={task.id}>
        <div className="house-room-id"><span>Phòng</span><b>{task.roomNumber}</b></div>
        <div className="house-room-meta"><b>Tầng {task.floor}</b><span>{task.cleaningStatus === 'DIRTY' ? 'Chờ bắt đầu' : 'Đang dọn'}</span></div>
        <div className="house-room-meta"><b>{task.cleaningStatus === 'DIRTY' ? 'Cần dọn' : 'Đã nhận việc'}</b><span>{task.maintained ? 'Đang bảo trì' : task.occupancy !== 'VACANT' ? 'Phòng chưa trống' : 'Sẵn sàng thao tác'}</span></div>
        <div className="house-assignment-controls"><button className="btn primary" disabled={update.isPending || assignments.isFetching || task.occupancy !== 'VACANT' || task.maintained}
          onClick={() => update.mutate(task)}>{task.cleaningStatus === 'DIRTY' ? 'Bắt đầu dọn' : 'Báo đã dọn xong'}</button>
          {task.cleaningStatus === 'CLEANING' && task.occupancy === 'VACANT' && !task.maintained && <ReportRoomIssue roomId={task.roomId} />}</div>
      </article>)}</div>}
    </>}
  </div>
}
