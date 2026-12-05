import AdminRecordsTable from '../../components/AdminRecordsTable'
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ops, post, put } from '../../api/operations'
import type { Service } from '../../api/operations'
import BranchPicker from '../../components/BranchPicker'
import SelectField from '../../components/controls/SelectField'
import { Badge, Result, State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'
import { vnd } from '../../lib'
const GROUPS: Record<string, string> = { FOOD_AND_BEVERAGE: 'Ăn uống', LAUNDRY: 'Giặt ủi', MINIBAR: 'Minibar', TRANSPORTATION: 'Đưa đón', OTHER: 'Khác' }
export default function LiveServicesPage() {
  const [branch, setBranch] = useState('')
  return <div className="op-page"><h1>Danh mục dịch vụ tính phí</h1><p>Đơn giá dùng khi lễ tân ghi nhận dịch vụ trong kỳ ở. Đây là danh mục riêng với lịch yêu cầu tiện ích của khách.</p><BranchPicker value={branch} onChange={setBranch} />
    {branch && <Services key={branch} branch={+branch} />}
  </div>
}
function Services({ branch }: { branch: number }) {
  const user = useActor()
  const query = useQuery({ queryKey: ['operations', user.id, 'services', branch], queryFn: () => Ops.services(branch) })
  const [form, setForm] = useState({ name: '', category: 'FOOD_AND_BEVERAGE', unit: '', price: 0 })
  const create = useCommand(() => post('/v1/management/services', { branchId: branch, ...form }), () => setForm({ ...form, name: '', unit: '' }))
  return <><State pending={query.isPending} error={query.error} retry={() => query.refetch()} /><button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Tải lại dịch vụ</button>
    <AdminRecordsTable label="Danh sách dịch vụ" headings={['Dịch vụ', 'Đơn giá', 'Trạng thái', 'Thao tác']} count={query.data?.length} empty="Chi nhánh chưa có dịch vụ tính phí.">
      {query.data?.map(service => <ServiceCard key={service.id + ':' + service.version} service={service} />)}
    </AdminRecordsTable>
    <details className="card"><summary>Thêm dịch vụ</summary><form className="op-form" onSubmit={e => { e.preventDefault(); if (!create.isPending) create.mutate(undefined) }}><fieldset disabled={create.isPending}>
      <label>Tên dịch vụ<input required maxLength={140} value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} /></label><label>Nhóm<SelectField value={form.category} onChange={e => setForm({ ...form, category: e.target.value })}>{Object.entries(GROUPS).map(([id, name]) => <option key={id} value={id}>{name}</option>)}</SelectField></label>
      <label>Đơn vị tính<input required maxLength={30} value={form.unit} onChange={e => setForm({ ...form, unit: e.target.value })} /></label><label>Đơn giá<input required type="number" min={0} step="0.01" value={form.price} onChange={e => setForm({ ...form, price: +e.target.value })} /></label>
    </fieldset><button className="btn primary" disabled={create.isPending}>Lưu dịch vụ</button><Result command={create} /></form></details></>
}
function ServiceCard({ service }: { service: Service }) {
  const [price, setPrice] = useState(service.price)
  const update = useCommand(() => put('/v1/management/services/' + service.id + '/price', { price, expectedVersion: service.version }))
  const stop = useCommand(() => post('/v1/management/services/' + service.id + '/stop', { expectedVersion: service.version }))
  const busy = update.isPending || stop.isPending
  return <tr><td><b>{service.name}</b><p>{GROUPS[service.serviceGroup] || service.category} · {service.unit}</p></td><td>{vnd(service.price)}</td><td><Badge value={service.active ? 'ACTIVE' : 'INACTIVE'} /></td><td>
    {service.active && <details><summary>Điều chỉnh dịch vụ</summary><form className="op-form" onSubmit={e => { e.preventDefault(); if (!busy) update.mutate(undefined) }}><label>Đơn giá mới<input type="number" required min={0} step="0.01" value={price} disabled={busy} onChange={e => setPrice(+e.target.value)} /></label><button className="btn" disabled={busy}>Cập nhật đơn giá</button>
      <button className="btn" type="button" disabled={busy} onClick={() => { if (confirm('Ngừng cung cấp dịch vụ này?')) stop.mutate(undefined) }}>Ngừng cung cấp</button></form></details>}
    <Result command={update} /><Result command={stop} />
  </td></tr>
}
