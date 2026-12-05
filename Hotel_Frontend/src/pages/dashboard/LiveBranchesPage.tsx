import AdminRecordsTable from '../../components/AdminRecordsTable'
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ops, post, put } from '../../api/operations'
import type { Branch } from '../../api/operations'
import TimeField from '../../components/controls/TimeField'
import { Badge, Result, State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'

export default function LiveBranchesPage() {
  const user = useActor(), [editing, setEditing] = useState<Branch | 'new' | null>(null)
  const query = useQuery({ queryKey: ['operations', user.id, 'branches'], queryFn: Ops.branches })
  const stop = useCommand((branch: Branch) => post('/v1/management/branches/' + branch.id + '/deactivate', { expectedVersion: branch.version }), () => setEditing(null))
  return <div className="op-page"><h1>Quản lý chi nhánh</h1><div className="op-actions"><button className="btn primary" onClick={() => setEditing('new')}>Thêm chi nhánh</button><button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Tải lại chi nhánh</button></div>
    <State pending={query.isPending} error={query.error} retry={() => query.refetch()} /><Result command={stop} />
    <AdminRecordsTable label="Danh sách chi nhánh" headings={['Chi nhánh', 'Liên hệ', 'Số phòng', 'Trạng thái', 'Thao tác']} count={query.data?.length}>
      {query.data?.map(b => <tr key={b.id}><td><b>{b.name}</b><p>{b.address} · {b.city}</p></td><td>{b.phone || 'Chưa có số liên hệ'}<small>Nhận {b.checkinTime.slice(0, 5)} · Trả {b.checkoutTime.slice(0, 5)}</small></td><td>{b.roomCount}</td><td><Badge value={b.active ? 'ACTIVE' : 'INACTIVE'} /></td>
      <td><div className="op-actions"><button className="btn" onClick={() => setEditing(b)}>Chỉnh thông tin</button>{b.active && <button className="btn" disabled={stop.isPending} onClick={() => { if (confirm('Ngừng chi nhánh ' + b.name + '? Hệ thống sẽ từ chối nếu còn đơn đang cần phục vụ.')) stop.mutate(b) }}>Ngừng hoạt động</button>}</div></td></tr>)}
    </AdminRecordsTable>
    {editing && <BranchEditor key={editing === 'new' ? 'new' : editing.id + ':' + editing.version} branch={editing === 'new' ? undefined : editing} close={() => setEditing(null)} />}
  </div>
}
function BranchEditor({ branch, close }: { branch?: Branch; close: () => void }) {
  const [form, setForm] = useState({ name: branch?.name || '', address: branch?.address || '', city: branch?.city || '', phone: branch?.phone || '', checkinTime: branch?.checkinTime.slice(0, 5) || '14:00', checkoutTime: branch?.checkoutTime.slice(0, 5) || '12:00' })
  const command = useCommand(() => branch ? put('/v1/management/branches/' + branch.id, { ...form, expectedVersion: branch.version }) : post('/v1/management/branches', form), close)
  return <form className="card op-form" onSubmit={e => { e.preventDefault(); if (!command.isPending) command.mutate(undefined) }}><h2>{branch ? 'Chỉnh' : 'Thêm'} chi nhánh</h2><fieldset disabled={command.isPending}>
    <label>Tên chi nhánh<input required maxLength={160} value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} /></label><label>Địa chỉ<input required value={form.address} onChange={e => setForm({ ...form, address: e.target.value })} /></label>
    <div className="op-grid"><label>Thành phố<input required maxLength={100} value={form.city} onChange={e => setForm({ ...form, city: e.target.value })} /></label><label>Điện thoại liên hệ<input required maxLength={25} value={form.phone} onChange={e => setForm({ ...form, phone: e.target.value })} /></label>
      <label>Giờ nhận phòng<TimeField required value={form.checkinTime} onChange={e => setForm({ ...form, checkinTime: e.target.value })} /></label><label>Giờ trả phòng<TimeField required value={form.checkoutTime} onChange={e => setForm({ ...form, checkoutTime: e.target.value })} /></label></div>
    </fieldset><Result command={command} /><div className="op-actions"><button className="btn" type="button" disabled={command.isPending} onClick={close}>Đóng</button><button className="btn primary" disabled={command.isPending}>Lưu chi nhánh</button></div>
  </form>
}
