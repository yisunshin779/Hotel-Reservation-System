import AdminRecordsTable from '../../components/AdminRecordsTable'
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ops, get, post, put } from '../../api/operations'
import type { PriceRule, RuleData, Promotion, PromotionData } from '../../api/operations'
import BranchPicker from '../../components/BranchPicker'
import DateField from '../../components/controls/DateField'
import TimeField from '../../components/controls/TimeField'
import SelectField from '../../components/controls/SelectField'
import { Badge, Result, State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'
import { today, vnd } from '../../lib'

export default function LivePricingPage() {
  const [tab, setTab] = useState('prices')
  return <div className="op-page"><h1>Giá & khuyến mãi</h1><p>Giá được áp dụng cho đơn mới; các khoản tiền đã chốt trong đơn được giữ theo nghiệp vụ backend.</p>
    <div className="op-actions"><button className={'btn ' + (tab === 'prices' ? 'primary' : '')} onClick={() => setTab('prices')}>Giá theo mùa</button><button className={'btn ' + (tab === 'promotions' ? 'primary' : '')} onClick={() => setTab('promotions')}>Mã ưu đãi</button></div>
    {tab === 'prices' ? <Prices /> : <Promotions />}
  </div>
}
function Prices() {
  const user = useActor(), [branch, setBranch] = useState(''), [type, setType] = useState('')
  const types = useQuery({ queryKey: ['operations', user.id, 'catalogue', branch, 'room-types'], enabled: !!branch, queryFn: () => Ops.targets(+branch, 'room-types') })
  return <><BranchPicker value={branch} onChange={id => { setBranch(id); setType('') }} /><label>Hạng phòng<SelectField value={type} onChange={e => setType(e.target.value)}><option value="">Chọn hạng phòng</option>{types.data?.filter(t => t.active).map(t => <option value={t.id} key={t.id}>{t.label}</option>)}</SelectField></label><State error={types.error} retry={() => types.refetch()} />
    {type && <Rules key={type} type={+type} />}</>
}
function Rules({ type }: { type: number }) {
  const user = useActor(), [editing, setEditing] = useState<PriceRule | 'new' | null>(null)
  const [month, setMonth] = useState(today())
  const query = useQuery({ queryKey: ['operations', user.id, 'prices', type], queryFn: () => Ops.prices(type) })
  const calendar = useQuery({ queryKey: ['operations', user.id, 'price-calendar', type, month.slice(0, 7)], queryFn: () => get<{ nights: { date: string; price: number; ruleName: string | null }[] }>('/v1/management/room-types/' + type + '/seasonal-prices/calendar', { year: +month.slice(0, 4), month: +month.slice(5, 7) }), enabled: !!month })
  const stop = useCommand((r: PriceRule) => post('/v1/management/room-types/' + type + '/seasonal-prices/' + r.id + '/stop', { expectedVersion: r.version }), () => setEditing(null))
  return <><div className="op-actions"><button className="btn primary" onClick={() => setEditing('new')}>Thêm mùa giá</button><button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Tải lại</button></div>
    <State pending={query.isPending} error={query.error} retry={() => query.refetch()} /><Result command={stop} />
    <AdminRecordsTable label="Danh sách mùa giá" headings={['Mùa giá', 'Thời gian áp dụng', 'Giá / đêm', 'Trạng thái', 'Thao tác']} count={query.data?.rules.length} empty="Chưa có mùa giá. Hệ thống dùng giá cơ bản của hạng phòng.">
      {query.data?.rules.map(rule => <tr key={rule.id}><td><b>{rule.data.name}</b><small>Ưu tiên {rule.data.priority}</small></td><td>{rule.data.startsOn} → {rule.data.endsOn}</td><td>{vnd(rule.data.nightlyPrice)}</td><td><Badge value={rule.status} /></td><td>{rule.status === 'ACTIVE' && <div className="op-actions"><button className="btn" onClick={() => setEditing(rule)}>Chỉnh mùa giá</button><button className="btn" disabled={stop.isPending} onClick={() => { if (confirm('Ngừng áp dụng mùa giá này cho các báo giá tiếp theo?')) stop.mutate(rule) }}>Ngừng áp dụng</button></div>}</td></tr>)}
    </AdminRecordsTable>
    {editing && <RuleEditor key={editing === 'new' ? 'new' : editing.id + ':' + editing.version} type={type} rule={editing === 'new' ? undefined : editing} close={() => setEditing(null)} />}
    <section className="card"><h2>Lịch giá thực tế theo đêm</h2><label>Chọn một ngày trong tháng<DateField value={month} onChange={e => setMonth(e.target.value)} required /></label><State pending={calendar.isPending} error={calendar.error} retry={() => calendar.refetch()} />
      <div className="wrap"><table><thead><tr><th>Đêm</th><th>Giá</th><th>Áp dụng</th></tr></thead><tbody>{calendar.data?.nights.map(n => <tr key={n.date}><td>{n.date}</td><td>{vnd(n.price)}</td><td>{n.ruleName || 'Giá cơ bản'}</td></tr>)}</tbody></table></div></section>
  </>
}
function RuleEditor({ type, rule, close }: { type: number; rule?: PriceRule; close: () => void }) {
  const [form, setForm] = useState<RuleData>(rule?.data || { name: '', startsOn: today(), endsOn: today(), nightlyPrice: 1000000, priority: 0 })
  const command = useCommand(() => rule ? put('/v1/management/room-types/' + type + '/seasonal-prices/' + rule.id, { expectedVersion: rule.version, data: form }) : post('/v1/management/room-types/' + type + '/seasonal-prices', form), close)
  return <form className="card op-form" onSubmit={e => { e.preventDefault(); if (!command.isPending) command.mutate(undefined) }}><h2>{rule ? 'Chỉnh' : 'Thêm'} mùa giá</h2><fieldset disabled={command.isPending}>
    <label>Tên mùa giá<input required maxLength={140} value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} /></label>
    <div className="op-grid"><label>Từ ngày<DateField required value={form.startsOn} onChange={e => setForm({ ...form, startsOn: e.target.value })} /></label><label>Đến hết ngày<DateField required min={form.startsOn} value={form.endsOn} onChange={e => setForm({ ...form, endsOn: e.target.value })} /></label>
    <label>Giá mỗi đêm<input required type="number" min={0.01} step="0.01" value={form.nightlyPrice} onChange={e => setForm({ ...form, nightlyPrice: +e.target.value })} /></label><label>Mức ưu tiên<input required type="number" step={1} value={form.priority} onChange={e => setForm({ ...form, priority: +e.target.value })} /></label></div></fieldset>
    <p>Hai mùa giá trùng ngày không được có cùng mức ưu tiên.</p><Result command={command} /><div className="op-actions"><button type="button" className="btn" disabled={command.isPending} onClick={close}>Đóng</button><button className="btn primary" disabled={command.isPending || form.endsOn < form.startsOn}>Lưu mùa giá</button></div>
  </form>
}
function Promotions() {
  const user = useActor(), [editing, setEditing] = useState<Promotion | 'new' | null>(null)
  const query = useQuery({ queryKey: ['operations', user.id, 'promotions'], queryFn: Ops.promotions })
  const status = useCommand((p: Promotion) => put('/v1/management/promotions/' + p.id + '/status', { expectedVersion: p.version, status: p.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE' }), () => setEditing(null))
  return <><div className="op-actions"><button className="btn primary" onClick={() => setEditing('new')}>Tạo mã ưu đãi</button><button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Tải lại mã ưu đãi</button></div>
    <State pending={query.isPending} error={query.error} retry={() => query.refetch()} /><Result command={status} />
    <AdminRecordsTable label="Danh sách mã ưu đãi" headings={['Chương trình', 'Ưu đãi', 'Sử dụng', 'Thời gian', 'Trạng thái', 'Thao tác']} count={query.data?.length}>
      {query.data?.map(p => <tr key={p.id}><td><b>{p.data.code}</b><p>{p.data.name}</p></td><td>{p.data.kind === 'PERCENT' ? p.data.amount + '%' : vnd(p.data.amount)}</td><td>{p.uses} / {p.data.maxUses ?? 'Không giới hạn'}</td><td>{new Date(p.data.startsAt).toLocaleDateString('vi-VN')}<small>đến {new Date(p.data.endsAt).toLocaleDateString('vi-VN')}</small></td><td><Badge value={p.status} /></td><td><div className="op-actions"><button className="btn" onClick={() => setEditing(p)}>Chỉnh mã</button><button className="btn" disabled={status.isPending} onClick={() => { if (confirm('Đổi trạng thái áp dụng mã ' + p.data.code + '?')) status.mutate(p) }}>{p.status === 'ACTIVE' ? 'Tạm ngưng' : 'Áp dụng lại'}</button></div></td></tr>)}
    </AdminRecordsTable>
    {editing && <PromotionEditor key={editing === 'new' ? 'new' : editing.id + ':' + editing.version} promotion={editing === 'new' ? undefined : editing} close={() => setEditing(null)} />}
  </>
}
function localTime(value: string) {
  const d = new Date(value)
  return { date: [d.getFullYear(), String(d.getMonth() + 1).padStart(2, '0'), String(d.getDate()).padStart(2, '0')].join('-'), time: String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0') }
}
function PromotionEditor({ promotion, close }: { promotion?: Promotion; close: () => void }) {
  const user = useActor(), [form, setForm] = useState<PromotionData>(() => promotion?.data || { code: '', name: '', kind: 'PERCENT', amount: 10, maxDiscount: null, startsAt: new Date(today() + 'T00:00').toISOString(), endsAt: new Date(Date.now() + 30 * 86400000).toISOString(), maxUses: null, perCustomerLimit: null, condition: { minOrder: 0, minNights: 1, roomTypeIds: [], customerScope: 'ALL_CUSTOMERS' } })
  const [start, setStart] = useState(localTime(form.startsAt)), [end, setEnd] = useState(localTime(form.endsAt))
  const used = !!promotion?.historicalUses
  const types = useQuery({ queryKey: ['operations', user.id, 'promotion-types'], queryFn: async () => {
    const branches = await Ops.branches()
    return (await Promise.all(branches.filter(b => b.active).map(async b => (await Ops.targets(b.id, 'room-types')).filter(t => t.active).map(t => ({ ...t, label: b.name + ' · ' + t.label }))))).flat()
  } })
  const command = useCommand(() => {
    const data = { ...form, startsAt: new Date(start.date + 'T' + start.time).toISOString(), endsAt: new Date(end.date + 'T' + end.time).toISOString() }
    return promotion ? put('/v1/management/promotions/' + promotion.id, { expectedVersion: promotion.version, data }) : post('/v1/management/promotions', data)
  }, close)
  const validWindow = !!start.date && !!end.date && !!start.time && !!end.time && new Date(end.date + 'T' + end.time) > new Date(start.date + 'T' + start.time)
  return <form className="card op-form" onSubmit={e => { e.preventDefault(); if (validWindow && !command.isPending) command.mutate(undefined) }}><h2>{promotion ? 'Chỉnh' : 'Tạo'} mã ưu đãi</h2>
    {used && <p>Mã đã có lịch sử sử dụng: chỉ thay đổi thời hạn và tổng lượt áp dụng.</p>}
    <fieldset disabled={command.isPending}><fieldset disabled={used}><div className="op-grid"><label>Mã ưu đãi<input required maxLength={40} value={form.code} onChange={e => setForm({ ...form, code: e.target.value.toUpperCase() })} /></label><label>Tên chương trình<input required maxLength={150} value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} /></label>
      <label>Loại giảm<SelectField value={form.kind} onChange={e => setForm({ ...form, kind: e.target.value as 'PERCENT' | 'FIXED' })}><option value="PERCENT">Phần trăm</option><option value="FIXED">Số tiền cố định</option></SelectField></label>
      <label>Mức giảm<input type="number" required min={0.01} step="0.01" max={form.kind === 'PERCENT' ? 100 : undefined} value={form.amount} onChange={e => setForm({ ...form, amount: +e.target.value })} /></label>
      <label>Giảm tối đa (để trống nếu không giới hạn)<input type="number" min={0} step="0.01" value={form.maxDiscount ?? ''} onChange={e => setForm({ ...form, maxDiscount: e.target.value ? +e.target.value : null })} /></label>
      <label>Lượt mỗi khách (không bắt buộc)<input type="number" min={1} value={form.perCustomerLimit ?? ''} onChange={e => setForm({ ...form, perCustomerLimit: e.target.value ? +e.target.value : null })} /></label>
      <label>Giá trị đơn tối thiểu<input type="number" min={0} step="0.01" value={form.condition.minOrder} onChange={e => setForm({ ...form, condition: { ...form.condition, minOrder: +e.target.value } })} /></label>
      <label>Số đêm tối thiểu<input type="number" min={1} value={form.condition.minNights} onChange={e => setForm({ ...form, condition: { ...form.condition, minNights: +e.target.value } })} /></label>
      <label>Nhóm khách<SelectField value={form.condition.customerScope} onChange={e => setForm({ ...form, condition: { ...form.condition, customerScope: e.target.value } })}>{Object.entries({ ALL_CUSTOMERS: 'Tất cả khách', FIRST_TIME_CUSTOMERS: 'Khách lần đầu', RETURNING_CUSTOMERS: 'Khách quay lại', FREQUENT_CUSTOMERS: 'Khách thường xuyên', VIP: 'Khách VIP' }).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</SelectField></label></div>
      <details><summary>Giới hạn hạng phòng (bỏ chọn tất cả để áp dụng mọi hạng)</summary><State pending={types.isPending} error={types.error} retry={() => types.refetch()} />
        {types.data?.map(t => <label key={t.id}><span><input type="checkbox" checked={form.condition.roomTypeIds.includes(t.id)} onChange={e => setForm({ ...form, condition: { ...form.condition, roomTypeIds: e.target.checked ? [...form.condition.roomTypeIds, t.id] : form.condition.roomTypeIds.filter(id => id !== t.id) } })} /> {t.label}</span></label>)}</details>
    </fieldset><div className="op-grid"><label>Ngày bắt đầu<DateField required value={start.date} onChange={e => setStart({ ...start, date: e.target.value })} /></label><label>Giờ bắt đầu<TimeField required value={start.time} onChange={e => setStart({ ...start, time: e.target.value })} /></label>
      <label>Ngày kết thúc<DateField required min={start.date} value={end.date} onChange={e => setEnd({ ...end, date: e.target.value })} /></label><label>Giờ kết thúc<TimeField required value={end.time} onChange={e => setEnd({ ...end, time: e.target.value })} /></label>
      <label>Tổng lượt (để trống nếu không giới hạn)<input type="number" min={1} value={form.maxUses ?? ''} onChange={e => setForm({ ...form, maxUses: e.target.value ? +e.target.value : null })} /></label></div>
    </fieldset><Result command={command} /><div className="op-actions"><button type="button" className="btn" disabled={command.isPending} onClick={close}>Đóng</button><button className="btn primary" disabled={command.isPending || !validWindow}>Lưu mã ưu đãi</button></div>
  </form>
}
