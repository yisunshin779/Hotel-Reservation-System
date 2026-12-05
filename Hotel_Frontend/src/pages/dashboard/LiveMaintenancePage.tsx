import AdminRecordsTable from '../../components/AdminRecordsTable'
import { RoomIssueInbox } from '../../components/RoomIssues'
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ops, post } from '../../api/operations'
import { LiveApi } from '../../api/backend'
import DateField from '../../components/controls/DateField'
import SelectField from '../../components/controls/SelectField'
import { Result, State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'
import { today } from '../../lib'

export default function LiveMaintenancePage() {
  const user = useActor()
  const isAdmin = user.role === 'admin'
  const [branch, setBranch] = useState(user.branchId || '')
  const [floorFilter, setFloorFilter] = useState('ALL')
  const [room, setRoom] = useState('')

  const branchQuery = useQuery({
    queryKey: ['operations', user.id, 'branch-options'],
    queryFn: Ops.branches,
    enabled: isAdmin,
  })
  const activeBranch = branch || (branchQuery.data?.[0] ? String(branchQuery.data[0].id) : '')

  const rooms = useQuery({
    queryKey: ['operations', user.id, 'maintenance-rooms', activeBranch],
    enabled: user.role === 'receptionist' || !!activeBranch,
    queryFn: async () =>
      isAdmin
        ? (await Ops.targets(+activeBranch, 'rooms')).filter(r => r.active).map(r => ({
            id: r.id,
            floor: r.floor ?? (Number(r.label.slice(0, -2)) || 1),
            name: `Phòng ${r.label} · Tầng ${r.floor ?? (Number(r.label.slice(0, -2)) || 1)}${r.roomTypeName ? ' · ' + r.roomTypeName : ''}`,
          }))
        : (await LiveApi.rooms()).map(r => ({
            id: r.roomId,
            floor: r.floor,
            name: `Phòng ${r.roomNumber} · Tầng ${r.floor}`,
          })),
  })

  const floors = Array.from(new Set((rooms.data ?? []).map(r => r.floor))).sort((a, b) => a - b)
  const visibleRooms = (rooms.data ?? []).filter(r => floorFilter === 'ALL' || String(r.floor) === floorFilter)

  return (
    <div className="op-page">
      <h1>Bảo trì phòng</h1>
      <p>Kiểm tra lịch khóa và lượng phòng còn lại theo từng tầng trước khi đưa phòng vào bảo trì.</p>
      <div className="card op-form">
        <div className="op-grid">
          {isAdmin && (
            <label>
              Chi nhánh
              <SelectField
                value={activeBranch}
                disabled={branchQuery.isPending}
                onChange={e => { setBranch(e.target.value); setFloorFilter('ALL'); setRoom('') }}
              >
                {branchQuery.data?.map(b => <option key={b.id} value={b.id}>{b.name} ({b.roomCount} phòng)</option>)}
              </SelectField>
            </label>
          )}
          <label>
            Lọc theo tầng
            <SelectField value={floorFilter} onChange={e => { setFloorFilter(e.target.value); setRoom('') }}>
              <option value="ALL">Tất cả tầng ({rooms.data?.length ?? 0} phòng)</option>
              {floors.map(f => <option key={f} value={String(f)}>Tầng {f}</option>)}
            </SelectField>
          </label>
          <label>
            Phòng cần kiểm tra
            <SelectField value={room} onChange={e => setRoom(e.target.value)}>
              <option value="">Chọn phòng ({visibleRooms.length} phòng)</option>
              {visibleRooms.map(r => <option key={r.id} value={r.id}>{r.name}</option>)}
            </SelectField>
          </label>
        </div>
      </div>
      <State pending={rooms.isFetching || (isAdmin && branchQuery.isPending)} error={rooms.error || branchQuery.error} retry={() => { void branchQuery.refetch(); void rooms.refetch() }} />
      {user.role === 'receptionist' && <RoomIssueInbox onRoom={id => { setFloorFilter('ALL'); setRoom(String(id)) }} />}
      {room && <Maintenance key={room} room={+room} />}
    </div>
  )
}

function Maintenance({ room }: { room: number }) {
  const user = useActor()
  const query = useQuery({ queryKey: ['operations', user.id, 'maintenance', room], queryFn: () => Ops.maintenance(room) })
  const [draft, setDraft] = useState({ roomId: room, startsOn: today(), endsOn: today(), reason: '' })
  const command = useCommand(() => post('/v1/maintenance/locks', draft), () => setDraft({ ...draft, reason: '' }))
  const close = useCommand((period: { id: number; version: number }) => post('/v1/maintenance/locks/' + period.id + '/close', { expectedVersion: period.version }))
  return (
    <>
      <State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
      <button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Tải lại lịch bảo trì</button>
      <AdminRecordsTable label="Lịch bảo trì phòng" headings={['Từ ngày', 'Đến ngày', 'Lý do', 'Trạng thái', 'Thao tác']} count={query.data?.periods.length} empty="Phòng chưa có lịch bảo trì.">
        {query.data?.periods.map(p => (
          <tr key={p.id}>
            <td>{p.startsOn}</td>
            <td>{p.endsOn}</td>
            <td><p className="op-note">{p.reason}</p></td>
            <td>{p.active ? 'Đang mở lịch khóa' : 'Đã kết thúc'}</td>
            <td>
              {p.active && query.data!.room.today >= p.startsOn && query.data!.room.today <= p.endsOn && (
                <button className="btn" disabled={close.isPending} onClick={() => { if (confirm('Kết thúc bảo trì và đưa phòng về bước kiểm tra dọn phòng?')) close.mutate(p) }}>
                  Kết thúc sớm
                </button>
              )}
            </td>
          </tr>
        ))}
      </AdminRecordsTable>
      <Result command={close} />
      {query.data && (
        <form className="card op-form" onSubmit={e => { e.preventDefault(); if (!command.isPending && confirm('Xác nhận khóa phòng trong khoảng ngày đã chọn?')) command.mutate(undefined) }}>
          <h2>Thêm lịch khóa phòng {query.data.room.number}</h2>
          <fieldset disabled={command.isPending}>
            <div className="op-grid">
              <label>Từ ngày<DateField required min={query.data.room.today} value={draft.startsOn} onChange={e => setDraft({ ...draft, startsOn: e.target.value })} /></label>
              <label>Đến hết ngày<DateField required min={draft.startsOn} value={draft.endsOn} onChange={e => setDraft({ ...draft, endsOn: e.target.value })} /></label>
            </div>
            <label>Lý do<textarea required rows={3} value={draft.reason} onChange={e => setDraft({ ...draft, reason: e.target.value })} /></label>
          </fieldset>
          <button className="btn primary" disabled={command.isPending || draft.endsOn < draft.startsOn || !draft.reason.trim()}>Tạo lịch bảo trì</button>
          <Result command={command} />
        </form>
      )}
    </>
  )
}
