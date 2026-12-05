import AdminRecordsTable from '../../components/AdminRecordsTable'
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ops, post, put } from '../../api/operations'
import type { CatalogueDetail, RoomDraft, TypeDraft } from '../../api/operations'
import BranchPicker from '../../components/BranchPicker'
import SelectField from '../../components/controls/SelectField'
import { Badge, Result, State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'
import { vnd } from '../../lib'

type Kind = 'rooms' | 'room-types'
export default function LiveCataloguePage() {
  const user = useActor()
  const [branch, setBranch] = useState(user.branchId || ''), [kind, setKind] = useState<Kind>('rooms')
  return <div className="op-page"><h1>Phòng & hạng phòng</h1><p>Quản lý thông tin, tiện nghi, ảnh và phòng thuộc chi nhánh. Hệ thống kiểm tra các đơn đang sử dụng trước khi cho phép thay đổi.</p>
    <BranchPicker value={branch} onChange={setBranch} /><div className="op-actions"><button className={'btn ' + (kind === 'rooms' ? 'primary' : '')} onClick={() => setKind('rooms')}>Danh sách phòng</button><button className={'btn ' + (kind === 'room-types' ? 'primary' : '')} onClick={() => setKind('room-types')}>Hạng phòng</button></div>
    {branch && <Catalogue key={branch + ':' + kind} branch={+branch} kind={kind} />}
  </div>
}
function Catalogue({ branch, kind }: { branch: number; kind: Kind }) {
  const user = useActor(), [selected, setSelected] = useState<number | 'new' | null>(null)
  const query = useQuery({ queryKey: ['operations', user.id, 'catalogue', branch, kind], queryFn: () => Ops.targets(branch, kind) })
  const detail = useQuery({ queryKey: ['operations', user.id, 'catalogue-detail', kind, selected], queryFn: () => Ops.catalogueDetail(kind, selected as number), enabled: typeof selected === 'number' })
  const stop = useCommand((id: number) => post('/v1/room-catalogue/' + kind + '/' + id + '/deactivate'), () => setSelected(null))
  return <><div className="op-actions"><button className="btn primary" onClick={() => setSelected('new')}>Thêm {kind === 'rooms' ? 'phòng' : 'hạng phòng'}</button><button className="btn" disabled={query.isFetching} onClick={() => { query.refetch(); if (typeof selected === 'number') detail.refetch() }}>Tải lại danh mục</button></div>
    <State pending={query.isPending} error={query.error} retry={() => query.refetch()} /><Result command={stop} />
    <AdminRecordsTable label={kind === 'rooms' ? 'Danh sách phòng' : 'Danh sách hạng phòng'} headings={[kind === 'rooms' ? 'Phòng' : 'Hạng phòng', 'Trạng thái', 'Thao tác']} count={query.data?.length}>
      {query.data?.map(target => <tr key={target.id}><td><b>{target.label}</b></td><td><Badge value={target.active ? 'ACTIVE' : 'INACTIVE'} /></td><td><button className="btn" onClick={() => setSelected(target.id)}>Xem / sửa</button></td></tr>)}
    </AdminRecordsTable>
    <State pending={typeof selected === 'number' && detail.isPending} error={detail.error} retry={() => detail.refetch()} />
    {selected === 'new' && <Editor key={'new-' + kind} branch={branch} kind={kind} close={() => setSelected(null)} />}
    {typeof selected === 'number' && detail.data && detail.data.target.id === selected && <><Editor key={kind + ':' + selected + ':' + detail.data.target.version} branch={branch} kind={kind} data={detail.data} close={() => setSelected(null)} />
      {detail.data.target.active && <button className="btn" disabled={stop.isPending} onClick={() => { if (confirm('Ngừng sử dụng mục này? Lịch sử liên quan vẫn được giữ.')) stop.mutate(selected) }}>Ngừng sử dụng {detail.data.target.label}</button>}</>}
  </>
}
function Editor({ branch, kind, data, close }: { branch: number; kind: Kind; data?: CatalogueDetail; close: () => void }) {
  const user = useActor()
  const types = useQuery({ queryKey: ['operations', user.id, 'catalogue', branch, 'room-types'], queryFn: () => Ops.targets(branch, 'room-types'), enabled: kind === 'rooms' })
  const [type, setType] = useState<TypeDraft>(data?.roomType || { name: '', description: '', capacity: 2, basePrice: 850000, areaM2: null, bedType: '', amenities: '', viewDescription: '', images: [] })
  const [room, setRoom] = useState<RoomDraft>(data?.room || { roomNumber: '', floor: 1, roomTypeId: 0, viewDirection: '' })
  const [images, setImages] = useState(type.images.join('\n'))
  const command = useCommand(() => {
    const body = kind === 'rooms' ? { ...room, expectedVersion: data?.target.version } : { ...type, images: images.split('\n').map(v => v.trim()).filter(Boolean), expectedVersion: data?.target.version }
    return data ? put('/v1/room-catalogue/' + kind + '/' + data.target.id, body) : post('/v1/room-catalogue/branches/' + branch + '/' + kind, body)
  }, close)
  return <form className="card op-form" onSubmit={e => { e.preventDefault(); if (!command.isPending) command.mutate(undefined) }}><h2>{data ? 'Cập nhật' : 'Thêm'} {kind === 'rooms' ? 'phòng' : 'hạng phòng'}</h2>
    <fieldset disabled={command.isPending || data?.target.active === false}>
      {kind === 'rooms' ? <><label>Số phòng<input required maxLength={20} value={room.roomNumber} onChange={e => setRoom({ ...room, roomNumber: e.target.value })} /></label>
        <label>Tầng<input required type="number" value={room.floor ?? ''} onChange={e => setRoom({ ...room, floor: e.target.value === '' ? null : +e.target.value })} /></label>
        <label>Hạng phòng<SelectField required value={room.roomTypeId || ''} onChange={e => setRoom({ ...room, roomTypeId: +e.target.value })}><option value="">Chọn hạng phòng</option>{types.data?.filter(t => t.active || t.id === room.roomTypeId).map(t => <option key={t.id} value={t.id}>{t.label}</option>)}</SelectField></label>
        <label>Hướng nhìn<input maxLength={80} value={room.viewDirection || ''} onChange={e => setRoom({ ...room, viewDirection: e.target.value })} /></label><State error={types.error} retry={() => types.refetch()} /></>
      : <><div className="op-grid"><label>Tên hạng phòng<input required maxLength={120} value={type.name} onChange={e => setType({ ...type, name: e.target.value })} /></label>
        <label>Sức chứa<input required type="number" min={1} value={type.capacity} onChange={e => setType({ ...type, capacity: +e.target.value })} /></label>
        <label>Giá cơ bản mỗi đêm<input required type="number" min={0.01} step="0.01" value={type.basePrice} onChange={e => setType({ ...type, basePrice: +e.target.value })} /></label>
        <label>Diện tích m²<input type="number" min={0.01} step="0.01" value={type.areaM2 ?? ''} onChange={e => setType({ ...type, areaM2: e.target.value ? +e.target.value : null })} /></label>
        <label>Loại giường<input maxLength={80} value={type.bedType || ''} onChange={e => setType({ ...type, bedType: e.target.value })} /></label>
        <label>Hướng nhìn<input value={type.viewDescription || ''} onChange={e => setType({ ...type, viewDescription: e.target.value })} /></label></div>
        <label>Mô tả<textarea aria-label="Mô tả" rows={4} value={type.description || ''} onChange={e => setType({ ...type, description: e.target.value })} /></label><label>Tiện nghi (ngăn bằng dấu phẩy)<textarea aria-label="Tiện nghi (ngăn bằng dấu phẩy)" value={type.amenities || ''} onChange={e => setType({ ...type, amenities: e.target.value })} /></label>
        <label>Đường dẫn ảnh (mỗi dòng một ảnh HTTPS)<textarea aria-label="Đường dẫn ảnh (mỗi dòng một ảnh HTTPS)" rows={4} value={images} onChange={e => setImages(e.target.value)} placeholder="https://..." /></label><p>Giá cơ bản: {vnd(type.basePrice)}. Chỉ nhập ảnh được phép sử dụng cho khách sạn.</p></>}
    </fieldset><Result command={command} /><div className="op-actions"><button type="button" className="btn" disabled={command.isPending} onClick={close}>Đóng</button>
    <button className="btn primary" disabled={command.isPending || data?.target.active === false}>Lưu thông tin</button></div>
  </form>
}
