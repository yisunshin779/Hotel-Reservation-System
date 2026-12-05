import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ops, post, put } from '../../api/operations'
import type { Branch, CatalogueDetail, RoomDraft, Target, TypeDraft } from '../../api/operations'
import { RoleRequestsApi } from '../../api/hotel'
import AdminRecordsTable from '../../components/AdminRecordsTable'
import SelectField from '../../components/controls/SelectField'
import { Badge, Result, State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'
import { vnd } from '../../lib'
import './LiveCataloguePage.css'

type Kind = 'rooms' | 'room-types'
type ViewMode = 'grid' | 'table'

const LIVE_STATUS_LABEL: Record<string, string> = {
  AVAILABLE: 'Sẵn sàng',
  OCCUPIED: 'Có khách',
  DIRTY: 'Cần dọn',
  CLEANING: 'Đang dọn',
  MAINTENANCE: 'Bảo trì',
  INACTIVE: 'Ngừng dùng',
}

function inferFloor(room: Target): number {
  if (typeof room.floor === 'number' && room.floor > 0) return room.floor
  const parsed = Number(room.label.slice(0, -2))
  return Number.isFinite(parsed) && parsed > 0 ? parsed : 1
}

function tierClass(name: string | null | undefined) {
  const lower = (name || '').toLowerCase()
  if (lower.includes('suite')) return 'tier-suite'
  if (lower.includes('deluxe')) return 'tier-deluxe'
  return 'tier-standard'
}

export default function LiveCataloguePage() {
  const user = useActor()
  const isAdmin = user.role === 'admin'
  const [selectedBranch, setSelectedBranch] = useState(user.branchId || '')
  const [kind, setKind] = useState<Kind>('rooms')

  const branchQuery = useQuery({
    queryKey: ['operations', user.id, 'catalogue-branches'],
    queryFn: async (): Promise<Pick<Branch, 'id' | 'name' | 'address' | 'city' | 'roomCount' | 'active'>[]> => {
      if (isAdmin) return Ops.branches()
      const list = await RoleRequestsApi.branches()
      return Promise.all(list.filter(b => String(b.id) === String(user.branchId)).map(async b => ({ id: b.id, name: b.name, address: '', city: b.city, roomCount: (await Ops.targets(b.id, 'rooms')).length, active: true })))
    },
  })

  const branches = isAdmin
    ? (branchQuery.data ?? [])
    : (branchQuery.data ?? []).filter(b => String(b.id) === String(user.branchId))

  const activeBranchId = selectedBranch || (branches[0] ? String(branches[0].id) : user.branchId || '')
  const currentBranch = branches.find(b => String(b.id) === activeBranchId)

  return (
    <div className="op-page">
      <header className="cat-header">
        <div>
          <span className="cat-eyebrow">SỨ HOTEL · {isAdmin ? 'QUẢN TRỊ DANH MỤC CHUỖI' : 'QUẢN LÝ KHÔNG GIAN CHI NHÁNH'}</span>
          <h1>Phòng & hạng phòng</h1>
          <p>
            Cấu trúc tiêu chuẩn mỗi chi nhánh gồm <b>5 tầng · 60 phòng</b> (12 phòng/tầng: 6 Standard, 4 Deluxe, 2 Suite).
            Chọn từng tầng để theo dõi trạng thái và chỉnh sửa nhanh mà không phải cuộn danh sách dài.
          </p>
        </div>
        <div className="cat-mode-tabs" role="tablist" aria-label="Chế độ danh mục">
          <button
            type="button"
            role="tab"
            aria-selected={kind === 'rooms'}
            className={'cat-mode-tab ' + (kind === 'rooms' ? 'active' : '')}
            onClick={() => setKind('rooms')}
          >
            Sơ đồ phòng theo tầng
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={kind === 'room-types'}
            className={'cat-mode-tab ' + (kind === 'room-types' ? 'active' : '')}
            onClick={() => setKind('room-types')}
          >
            Hạng phòng
          </button>
        </div>
      </header>

      <State pending={branchQuery.isPending} error={branchQuery.error} retry={() => branchQuery.refetch()} />

      {branches.length > 0 && (
        <section className="cat-branch-bar" aria-label="Chi nhánh đang xem">
          {isAdmin ? (
            <div className="cat-branch-pills" role="tablist" aria-label="Chọn chi nhánh">
              {branches.map(b => (
                <button
                  key={b.id}
                  type="button"
                  role="tab"
                  aria-selected={String(b.id) === activeBranchId}
                  className={'cat-branch-pill ' + (String(b.id) === activeBranchId ? 'active' : '')}
                  onClick={() => setSelectedBranch(String(b.id))}
                >
                  <span>{b.name}</span>
                  <small>{b.roomCount} phòng{!b.active ? ' · Ngừng' : ''}</small>
                </button>
              ))}
            </div>
          ) : (
            <div className="cat-branch-fixed">
              <span>Chi nhánh phụ trách:</span>
              <b>{currentBranch?.name || ('Chi nhánh #' + activeBranchId)}</b>
              {currentBranch?.city && <span>· {currentBranch.city}</span>}
            </div>
          )}
          {currentBranch?.address && <small className="op-note">{currentBranch.address}</small>}
        </section>
      )}

      {activeBranchId && (
        <BranchCatalogue
          key={activeBranchId + ':' + kind}
          branch={Number(activeBranchId)}
          branchName={currentBranch?.name || ''}
          kind={kind}
        />
      )}
    </div>
  )
}

function BranchCatalogue({ branch, branchName, kind }: { branch: number; branchName: string; kind: Kind }) {
  const user = useActor()
  const [floor, setFloor] = useState<number>(1)
  const [typeFilter, setTypeFilter] = useState<string>('ALL')
  const [statusFilter, setStatusFilter] = useState<string>('ALL')
  const [search, setSearch] = useState('')
  const [viewMode, setViewMode] = useState<ViewMode>('grid')
  const [editing, setEditing] = useState<{ id: number | 'new'; defaultFloor?: number } | null>(null)

  const roomsQuery = useQuery({
    queryKey: ['operations', user.id, 'catalogue', branch, 'rooms'],
    queryFn: () => Ops.targets(branch, 'rooms'),
  })
  const typesQuery = useQuery({
    queryKey: ['operations', user.id, 'catalogue', branch, 'room-types'],
    queryFn: () => Ops.targets(branch, 'room-types'),
  })

  const selectedId = editing && typeof editing.id === 'number' ? editing.id : null
  const detailQuery = useQuery({
    queryKey: ['operations', user.id, 'catalogue-detail', kind, selectedId],
    queryFn: () => Ops.catalogueDetail(kind, selectedId!),
    enabled: selectedId != null,
  })

  const allRooms = roomsQuery.data ?? []
  const allTypes = typesQuery.data ?? []
  const floors = Array.from(new Set(allRooms.map(inferFloor))).sort((a, b) => a - b)
  const activeFloor = floors.includes(floor) ? floor : (floors[0] ?? 1)

  const countByStatus = (statuses: string[]) =>
    allRooms.filter(r => statuses.includes(r.liveStatus || (r.active ? 'AVAILABLE' : 'INACTIVE'))).length

  const totalActiveRooms = allRooms.filter(r => r.active).length
  const availableCount = countByStatus(['AVAILABLE'])
  const occupiedCount = countByStatus(['OCCUPIED'])
  const housekeepingCount = countByStatus(['DIRTY', 'CLEANING'])
  const unavailableCount = countByStatus(['MAINTENANCE', 'INACTIVE'])

  const trimmedSearch = search.trim().toLowerCase()
  const baseRooms = trimmedSearch
    ? allRooms.filter(r =>
        r.label.toLowerCase().includes(trimmedSearch) ||
        (r.roomTypeName || '').toLowerCase().includes(trimmedSearch) ||
        (r.viewDirection || '').toLowerCase().includes(trimmedSearch))
    : allRooms.filter(r => inferFloor(r) === activeFloor)

  const filteredRooms = baseRooms.filter(r => {
    const st = r.liveStatus || (r.active ? 'AVAILABLE' : 'INACTIVE')
    if (typeFilter !== 'ALL' && (r.roomTypeName || '') !== typeFilter) return false
    if (statusFilter === 'DIRTY_CLEANING') return st === 'DIRTY' || st === 'CLEANING'
    if (statusFilter !== 'ALL' && st !== statusFilter) return false
    return true
  })

  const busy = roomsQuery.isFetching || typesQuery.isFetching
  const refreshAll = () => {
    void roomsQuery.refetch()
    void typesQuery.refetch()
    if (selectedId != null) void detailQuery.refetch()
  }

  return (
    <>
      <section className="cat-kpis" aria-label="Tổng quan số lượng phòng chi nhánh">
        <div className="cat-kpi">
          <span className="cat-kpi-label">Quy mô đang hoạt động</span>
          <strong>{totalActiveRooms}</strong>
          <small>{floors.length || 5} tầng · tổng {allRooms.length} phòng</small>
        </div>
        <div className="cat-kpi">
          <span className="cat-kpi-label"><i className="cat-dot available" />Sẵn sàng</span>
          <strong>{availableCount}</strong>
          <small>Có thể xếp khách ngay</small>
        </div>
        <div className="cat-kpi">
          <span className="cat-kpi-label"><i className="cat-dot occupied" />Đang có khách</span>
          <strong>{occupiedCount}</strong>
          <small>Phòng đang lưu trú</small>
        </div>
        <div className="cat-kpi">
          <span className="cat-kpi-label"><i className="cat-dot dirty" />Cần dọn / Đang dọn</span>
          <strong>{housekeepingCount}</strong>
          <small>Chờ buồng phòng hoàn tất</small>
        </div>
        <div className="cat-kpi">
          <span className="cat-kpi-label"><i className="cat-dot maintenance" />Bảo trì / Ngừng dùng</span>
          <strong>{unavailableCount}</strong>
          <small>Tạm khóa khỏi tồn bán</small>
        </div>
      </section>

      <div className="op-actions" style={{ justifyContent: 'space-between' }}>
        <div className="op-actions">
          <button
            type="button"
            className="btn primary"
            onClick={() => setEditing({ id: 'new', defaultFloor: activeFloor })}
          >
            + Thêm {kind === 'rooms' ? `phòng (Tầng ${activeFloor})` : 'hạng phòng'}
          </button>
          <button type="button" className="btn" disabled={busy} onClick={refreshAll}>
            {busy ? 'Đang đồng bộ…' : 'Làm mới dữ liệu'}
          </button>
        </div>
        {branchName && <span className="op-note">{branchName} · Chuẩn {allTypes.filter(t => t.active).length} hạng phòng</span>}
      </div>

      <State pending={roomsQuery.isPending || typesQuery.isPending} error={roomsQuery.error || typesQuery.error} retry={refreshAll} />

      {kind === 'rooms' ? (
        <section className="cat-floor-panel" aria-label="Sơ đồ phòng theo từng tầng">
          {floors.length > 0 && (
            <div className="cat-floor-tabs" role="tablist" aria-label="Chọn tầng">
              {floors.map(f => {
                const onThisFloor = allRooms.filter(r => inferFloor(r) === f)
                const readyOnFloor = onThisFloor.filter(r => (r.liveStatus || 'AVAILABLE') === 'AVAILABLE' && r.active).length
                const isSelected = !trimmedSearch && f === activeFloor
                return (
                  <button
                    key={f}
                    type="button"
                    role="tab"
                    aria-selected={isSelected}
                    className={'cat-floor-tab ' + (isSelected ? 'active' : '')}
                    onClick={() => { setFloor(f); setSearch('') }}
                  >
                    <b>Tầng {f}</b>
                    <span>{onThisFloor.length} phòng · {readyOnFloor} sẵn sàng</span>
                  </button>
                )
              })}
            </div>
          )}

          <div className="cat-toolbar">
            <div className="cat-chip-groups">
              <div className="cat-chips" role="group" aria-label="Lọc theo hạng phòng">
                <button type="button" className={'cat-chip ' + (typeFilter === 'ALL' ? 'active' : '')} onClick={() => setTypeFilter('ALL')}>
                  Tất cả hạng
                </button>
                {allTypes.map(t => (
                  <button
                    key={t.id}
                    type="button"
                    className={'cat-chip ' + (typeFilter === t.label ? 'active' : '')}
                    onClick={() => setTypeFilter(t.label)}
                  >
                    {t.label}
                  </button>
                ))}
              </div>

              <div className="cat-chips" role="group" aria-label="Lọc theo trạng thái">
                {[
                  { key: 'ALL', label: 'Mọi trạng thái' },
                  { key: 'AVAILABLE', label: 'Sẵn sàng' },
                  { key: 'OCCUPIED', label: 'Có khách' },
                  { key: 'DIRTY_CLEANING', label: 'Dọn phòng' },
                  { key: 'MAINTENANCE', label: 'Bảo trì' },
                  { key: 'INACTIVE', label: 'Ngừng dùng' },
                ].map(item => (
                  <button
                    key={item.key}
                    type="button"
                    className={'cat-chip ' + (statusFilter === item.key ? 'active' : '')}
                    onClick={() => setStatusFilter(item.key)}
                  >
                    {item.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="cat-toolbar-right">
              <input
                className="cat-search"
                placeholder="Tìm số phòng (VD: 308)…"
                aria-label="Tìm nhanh số phòng"
                value={search}
                onChange={e => setSearch(e.target.value)}
              />
              <div className="cat-mode-tabs" role="group" aria-label="Kiểu hiển thị">
                <button type="button" className={'cat-mode-tab ' + (viewMode === 'grid' ? 'active' : '')} onClick={() => setViewMode('grid')}>
                  Thẻ phòng
                </button>
                <button type="button" className={'cat-mode-tab ' + (viewMode === 'table' ? 'active' : '')} onClick={() => setViewMode('table')}>
                  Bảng gọn
                </button>
              </div>
            </div>
          </div>

          <div className="cat-floor-heading">
            <h2>
              {trimmedSearch
                ? `Kết quả tìm kiếm "${search.trim()}" trên toàn chi nhánh`
                : `Tầng ${activeFloor} · Sơ đồ không gian lưu trú`}
            </h2>
            <span>Hiển thị {filteredRooms.length} phòng{!trimmedSearch ? ` thuộc Tầng ${activeFloor}` : ''}</span>
          </div>

          {!roomsQuery.isPending && filteredRooms.length === 0 && (
            <p className="admin-records-empty">Không có phòng nào khớp điều kiện lọc trên {trimmedSearch ? 'chi nhánh này' : `Tầng ${activeFloor}`}.</p>
          )}

          {viewMode === 'grid' ? (
            <div className="cat-room-grid">
              {filteredRooms.map(room => {
                const st = room.liveStatus || (room.active ? 'AVAILABLE' : 'INACTIVE')
                const roomFloor = inferFloor(room)
                return (
                  <button
                    key={room.id}
                    type="button"
                    className={`cat-room-card status-${st}`}
                    onClick={() => setEditing({ id: room.id, defaultFloor: roomFloor })}
                  >
                    <div className="cat-room-top">
                      <span className="cat-room-no">P.{room.label}</span>
                      <span className={`cat-status-pill status-${st}`}>
                        {LIVE_STATUS_LABEL[st] ?? st}
                      </span>
                    </div>
                    <div className="cat-room-mid">
                      <span className={`cat-tier ${tierClass(room.roomTypeName)}`}>
                        {room.roomTypeName || 'Hạng chuẩn'}
                      </span>
                      <span className="cat-room-meta">
                        Tầng {roomFloor}
                        {room.capacity ? ` · ${room.capacity} khách` : ''}
                        {room.areaM2 ? ` · ${room.areaM2}m²` : ''}
                      </span>
                    </div>
                    {room.viewDirection && (
                      <div className="cat-room-meta">{room.viewDirection}</div>
                    )}
                    <div className="cat-room-foot">
                      <span className="cat-room-price">{room.basePrice != null ? vnd(room.basePrice) + '/đêm' : '—'}</span>
                      <span className="cat-room-edit">Chỉnh sửa →</span>
                    </div>
                  </button>
                )
              })}
            </div>
          ) : (
            <AdminRecordsTable
              label={trimmedSearch ? 'Kết quả tìm phòng' : `Danh sách phòng Tầng ${activeFloor}`}
              headings={['Số phòng', 'Tầng', 'Hạng phòng', 'Hướng nhìn & Sức chứa', 'Giá cơ bản', 'Trạng thái', 'Thao tác']}
              count={filteredRooms.length}
            >
              {filteredRooms.map(room => {
                const st = room.liveStatus || (room.active ? 'AVAILABLE' : 'INACTIVE')
                const roomFloor = inferFloor(room)
                return (
                  <tr key={room.id}>
                    <td><b>Phòng {room.label}</b></td>
                    <td>Tầng {roomFloor}</td>
                    <td><span className={`cat-tier ${tierClass(room.roomTypeName)}`}>{room.roomTypeName || '—'}</span></td>
                    <td>
                      {room.viewDirection || 'Tiêu chuẩn'}
                      <small>{room.capacity ? `Tối đa ${room.capacity} khách` : ''}{room.areaM2 ? ` · ${room.areaM2} m²` : ''}</small>
                    </td>
                    <td>{room.basePrice != null ? vnd(room.basePrice) : '—'}</td>
                    <td><span className={`cat-status-pill status-${st}`}>{LIVE_STATUS_LABEL[st] ?? st}</span></td>
                    <td>
                      <button type="button" className="btn" onClick={() => setEditing({ id: room.id, defaultFloor: roomFloor })}>
                        Xem / sửa
                      </button>
                    </td>
                  </tr>
                )
              })}
            </AdminRecordsTable>
          )}
        </section>
      ) : (
        <section className="cat-type-grid" aria-label="Danh sách hạng phòng">
          {allTypes.map(t => (
            <article key={t.id} className={'cat-type-card ' + (!t.active ? 'inactive' : '')}>
              <div className="cat-type-head">
                <div>
                  <span className={`cat-tier ${tierClass(t.label)}`}>{t.label}</span>
                  <h3>Hạng {t.label}</h3>
                </div>
                <Badge value={t.active ? 'ACTIVE' : 'INACTIVE'} />
              </div>

              <div className="cat-type-price">
                {t.basePrice != null ? vnd(t.basePrice) : '—'} <small>/ đêm tiêu chuẩn</small>
              </div>

              <div className="cat-type-specs">
                <div><span>Số phòng đang mở</span><b>{t.roomCount ?? 0} phòng</b></div>
                <div><span>Sức chứa tiêu chuẩn</span><b>{t.capacity ? `${t.capacity} khách` : '—'}</b></div>
                <div><span>Diện tích</span><b>{t.areaM2 ? `${t.areaM2} m²` : 'Đang cập nhật'}</b></div>
                <div><span>Loại giường</span><b>{t.bedType || 'Tiêu chuẩn khách sạn'}</b></div>
              </div>

              {t.viewDirection && <p className="op-note" style={{ margin: 0 }}>Tầm nhìn: {t.viewDirection}</p>}

              <div className="op-actions" style={{ marginTop: 'auto' }}>
                <button type="button" className="btn primary" onClick={() => setEditing({ id: t.id })}>
                  Chỉnh sửa hạng phòng
                </button>
              </div>
            </article>
          ))}
        </section>
      )}

      {editing && (
        <CatalogueModal
          key={kind + ':' + String(editing.id) + ':' + (detailQuery.data?.target.version ?? 'new')}
          branch={branch}
          kind={kind}
          editing={editing}
          detail={selectedId != null && detailQuery.data?.target.id === selectedId ? detailQuery.data : undefined}
          loading={selectedId != null && detailQuery.isPending}
          loadError={selectedId != null ? detailQuery.error : null}
          retryLoad={() => detailQuery.refetch()}
          types={allTypes}
          close={() => setEditing(null)}
        />
      )}
    </>
  )
}

function CatalogueModal({
  branch,
  kind,
  editing,
  detail,
  loading,
  loadError,
  retryLoad,
  types,
  close,
}: {
  branch: number
  kind: Kind
  editing: { id: number | 'new'; defaultFloor?: number }
  detail?: CatalogueDetail
  loading: boolean
  loadError: Error | null
  retryLoad: () => void
  types: Target[]
  close: () => void
}) {
  const isNew = editing.id === 'new'
  const firstActiveType = types.find(t => t.active)?.id ?? 0
  const defaultFloor = editing.defaultFloor ?? 1

  const [type, setType] = useState<TypeDraft>(
    detail?.roomType || {
      name: '',
      description: '',
      capacity: 2,
      basePrice: 850000,
      areaM2: 25,
      bedType: 'Giường đôi Queen',
      amenities: 'Wifi tốc độ cao, Điều hòa, Smart TV',
      viewDescription: '',
      images: [],
    }
  )
  const [room, setRoom] = useState<RoomDraft>(
    detail?.room || {
      roomNumber: '',
      floor: defaultFloor,
      roomTypeId: firstActiveType,
      viewDirection: '',
    }
  )
  const [images, setImages] = useState((detail?.roomType?.images ?? []).join('\n'))

  const saveCommand = useCommand(() => {
    const body = kind === 'rooms'
      ? { ...room, expectedVersion: detail?.target.version }
      : { ...type, images: images.split('\n').map(v => v.trim()).filter(Boolean), expectedVersion: detail?.target.version }
    return detail
      ? put('/v1/room-catalogue/' + kind + '/' + detail.target.id, body)
      : post('/v1/room-catalogue/branches/' + branch + '/' + kind, body)
  }, close)

  const deactivateCommand = useCommand(
    () => post('/v1/room-catalogue/' + kind + '/' + detail!.target.id + '/deactivate'),
    close
  )

  const busy = saveCommand.isPending || deactivateCommand.isPending
  const isInactive = detail?.target.active === false

  return (
    <div className="cat-modal-backdrop" onClick={e => { if (e.target === e.currentTarget && !busy) close() }}>
      <div className="cat-modal" role="dialog" aria-modal="true" aria-label={isNew ? 'Thêm mới' : 'Chỉnh sửa danh mục'}>
        <div className="cat-modal-head">
          <h2>
            {isNew ? 'Thêm mới ' : 'Cấu hình '}
            {kind === 'rooms' ? (detail ? `Phòng ${detail.target.label}` : 'phòng') : (detail ? `Hạng ${detail.target.label}` : 'hạng phòng')}
          </h2>
          <button type="button" className="btn" disabled={busy} onClick={close}>✕ Đóng</button>
        </div>

        <State pending={loading} error={loadError} retry={retryLoad} />

        {(isNew || detail) && (
          <form className="op-form" onSubmit={e => { e.preventDefault(); if (!busy && !isInactive) saveCommand.mutate(undefined) }}>
            {isInactive && (
              <p className="op-note">Mục này đã ngừng sử dụng để bảo toàn lịch sử đơn đặt phòng và hóa đơn.</p>
            )}
            <fieldset disabled={busy || isInactive}>
              {kind === 'rooms' ? (
                <div className="op-grid">
                  <label>
                    Số phòng
                    <input required maxLength={20} placeholder={`VD: ${defaultFloor}13`} value={room.roomNumber} onChange={e => setRoom({ ...room, roomNumber: e.target.value })} />
                  </label>
                  <label>
                    Tầng (1 – 5 tiêu chuẩn)
                    <input required type="number" min={1} max={30} value={room.floor ?? ''} onChange={e => setRoom({ ...room, floor: e.target.value === '' ? null : +e.target.value })} />
                  </label>
                  <label>
                    Hạng phòng
                    <SelectField required value={room.roomTypeId || ''} onChange={e => setRoom({ ...room, roomTypeId: +e.target.value })}>
                      <option value="">Chọn hạng phòng</option>
                      {types.filter(t => t.active || t.id === room.roomTypeId).map(t => (
                        <option key={t.id} value={t.id}>{t.label}{t.basePrice != null ? ` (${vnd(t.basePrice)})` : ''}</option>
                      ))}
                    </SelectField>
                  </label>
                  <label>
                    Hướng nhìn
                    <input maxLength={80} placeholder="VD: Hướng phố / Biển" value={room.viewDirection || ''} onChange={e => setRoom({ ...room, viewDirection: e.target.value })} />
                  </label>
                </div>
              ) : (
                <>
                  <div className="op-grid">
                    <label>Tên hạng phòng<input required maxLength={120} value={type.name} onChange={e => setType({ ...type, name: e.target.value })} /></label>
                    <label>Sức chứa (khách)<input required type="number" min={1} value={type.capacity} onChange={e => setType({ ...type, capacity: +e.target.value })} /></label>
                    <label>Giá cơ bản mỗi đêm (₫)<input required type="number" min={0.01} step="0.01" value={type.basePrice} onChange={e => setType({ ...type, basePrice: +e.target.value })} /></label>
                    <label>Diện tích (m²)<input type="number" min={0.01} step="0.01" value={type.areaM2 ?? ''} onChange={e => setType({ ...type, areaM2: e.target.value ? +e.target.value : null })} /></label>
                    <label>Loại giường<input maxLength={80} value={type.bedType || ''} onChange={e => setType({ ...type, bedType: e.target.value })} /></label>
                    <label>Hướng nhìn tiêu chuẩn<input value={type.viewDescription || ''} onChange={e => setType({ ...type, viewDescription: e.target.value })} /></label>
                  </div>
                  <label>Mô tả<textarea aria-label="Mô tả" rows={3} value={type.description || ''} onChange={e => setType({ ...type, description: e.target.value })} /></label>
                  <label>Tiện nghi (ngăn cách bằng dấu phẩy)<textarea aria-label="Tiện nghi (ngăn cách bằng dấu phẩy)" rows={2} value={type.amenities || ''} onChange={e => setType({ ...type, amenities: e.target.value })} /></label>
                  <label>Đường dẫn ảnh (mỗi dòng một ảnh HTTPS)<textarea aria-label="Đường dẫn ảnh (mỗi dòng một ảnh HTTPS)" rows={3} value={images} onChange={e => setImages(e.target.value)} placeholder="https://..." /></label>
                  <p className="op-note">Giá hiển thị: <b>{vnd(type.basePrice)}</b> / đêm.</p>
                </>
              )}
            </fieldset>

            <Result command={saveCommand} />
            <Result command={deactivateCommand} message="Đã ngừng sử dụng mục này." />

            <div className="op-actions" style={{ justifyContent: 'space-between', marginTop: 8 }}>
              <div>
                {detail && detail.target.active && (
                  <button
                    type="button"
                    className="btn"
                    disabled={busy}
                    onClick={() => {
                      if (confirm(`Ngừng sử dụng ${kind === 'rooms' ? 'Phòng ' : 'Hạng '}${detail.target.label}? Hệ thống sẽ từ chối nếu còn đơn đang cần phục vụ.`)) {
                        deactivateCommand.mutate(undefined)
                      }
                    }}
                  >
                    Ngừng sử dụng
                  </button>
                )}
              </div>
              <div className="op-actions">
                <button type="button" className="btn" disabled={busy} onClick={close}>Hủy</button>
                {!isInactive && (
                  <button className="btn primary" disabled={busy}>
                    {isNew ? 'Tạo mới' : 'Lưu cập nhật'}
                  </button>
                )}
              </div>
            </div>
          </form>
        )}
      </div>
    </div>
  )
}
