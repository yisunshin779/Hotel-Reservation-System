import SelectField from '../../components/controls/SelectField'
import DateField from '../../components/controls/DateField'
import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useMutation, useQuery } from '@tanstack/react-query'
import { LiveApi } from '../../api/backend'
import type { ReportFilter, ReportType } from '../../api/backend'
import { useAuth } from '../../store/auth'
import { BookingBreakdown, TrendChart } from '../../components/overview/OverviewCharts'
import { checkOverviewReport, display, metric, presetRange, rangeError } from '../../lib/overview'
import type { OverviewPreset } from '../../lib/overview'
import './OverviewPage.css'
import './LiveReportsPage.css'

const TYPES: { id: ReportType; label: string; description: string; key: string; kind: 'money' | 'percent' | 'count'; stats: string[] }[] = [
  { id: 'revenue', label: 'Doanh thu', description: 'Doanh thu từ hóa đơn đã đóng, hoàn tiền và điều chỉnh trong kỳ.', key: 'netRevenue', kind: 'money', stats: ['netRevenue', 'invoiceTotal', 'refundTotal'] },
  { id: 'occupancy', label: 'Công suất', description: 'Tỷ lệ đêm phòng đã bán trên số đêm phòng có thể bán.', key: 'occupancyRate', kind: 'percent', stats: ['occupancyRate', 'soldRoomNights', 'availableRoomNights'] },
  { id: 'reservations', label: 'Đơn đặt phòng', description: 'Số đơn được tạo trong kỳ, phân theo trạng thái hiện tại.', key: 'totalReservations', kind: 'count', stats: ['totalReservations', 'confirmedCount', 'cancellationRate'] },
  { id: 'promotions', label: 'Khuyến mãi', description: 'Hiệu quả các mã ưu đãi đã phát sinh lượt sử dụng trong kỳ.', key: 'discountTotal', kind: 'money', stats: ['usageCount', 'discountTotal', 'reversedUsageCount'] },
]
const LABELS: Record<string, string> = {
  periodStart: 'Kỳ báo cáo', netRevenue: 'Doanh thu thuần', invoiceTotal: 'Tổng hóa đơn', refundTotal: 'Tiền hoàn',
  closedInvoiceCount: 'Hóa đơn đã đóng', refundCount: 'Lượt hoàn tiền', adjustmentCount: 'Lượt điều chỉnh',
  adjustmentTotal: 'Tiền điều chỉnh', roomAmount: 'Tiền phòng', serviceAmount: 'Tiền dịch vụ',
  extrasAmount: 'Phụ thu', discountAmount: 'Giảm giá hóa đơn', taxAmount: 'Thuế', totalReservations: 'Tổng số đơn',
  pendingPaymentCount: 'Chờ thanh toán', confirmedCount: 'Đã xác nhận', checkedInCount: 'Đang lưu trú',
  checkedOutCount: 'Đã trả phòng', cancelledCount: 'Đã hủy / hết hạn', noShowCount: 'Không đến',
  cancellationRate: 'Tỷ lệ hủy', noShowRate: 'Tỷ lệ không đến', occupancyRate: 'Công suất',
  soldRoomNights: 'Đêm phòng đã bán', availableRoomNights: 'Đêm phòng có thể bán', usageCount: 'Lượt sử dụng',
  reversedUsageCount: 'Lượt hoàn tác', discountTotal: 'Tổng ưu đãi đã áp dụng', code: 'Mã ưu đãi', name: 'Tên chương trình',
}
const MONEY = new Set(['netRevenue', 'invoiceTotal', 'refundTotal', 'adjustmentTotal', 'roomAmount', 'serviceAmount', 'extrasAmount', 'discountAmount', 'taxAmount', 'discountTotal'])
const format = (key: string, value: unknown) => typeof value === 'number'
  ? display(value, MONEY.has(key) ? 'money' : key.endsWith('Rate') ? 'percent' : 'count')
  : value == null ? '—' : key === 'periodStart' ? String(value).split('-').reverse().join('/') : String(value)
const COLUMNS: Record<ReportType, string[]> = {
  revenue: ['periodStart', 'netRevenue', 'invoiceTotal', 'refundTotal'],
  occupancy: ['periodStart', 'occupancyRate', 'soldRoomNights', 'availableRoomNights'],
  reservations: ['periodStart', 'totalReservations', 'confirmedCount', 'cancelledCount', 'noShowCount'],
  promotions: ['code', 'name', 'usageCount', 'discountTotal', 'reversedUsageCount'],
}
export default function LiveReportsPage() {
  const user = useAuth(s => s.user)
  const manager = user?.role === 'manager'
  const [params] = useSearchParams()
  const [type, setType] = useState<ReportType>('revenue')
  const [applied, setApplied] = useState<ReportFilter>(() => {
    const defaults = { ...presetRange('month'), groupBy: 'DAY' as const }
    const from = params.get('from') ?? defaults.from, to = params.get('to') ?? defaults.to
    const branch = Number(params.get('branchId'))
    const group = params.get('groupBy')
    return { ...(!rangeError(from, to) ? { from, to } : defaults), groupBy: group === 'WEEK' || group === 'MONTH' ? group : 'DAY', branchId: Number.isSafeInteger(branch) && branch > 0 ? branch : undefined }
  })
  const [draft, setDraft] = useState(applied)
  const [preset, setPreset] = useState<OverviewPreset | 'custom'>(params.size ? 'custom' : 'month')
  const options = useQuery({ queryKey: ['report-options', user?.id], queryFn: LiveApi.reportOptions })
  const branches = options.data?.branches ?? []
  const branchId = manager ? branches[0]?.id : applied.branchId
  const allowed = branchId == null || branches.some(b => b.id === branchId)
  const filter = { ...applied, branchId }
  const validation = rangeError(draft.from, draft.to)
  const ready = options.isSuccess && branches.length > 0 && allowed && !rangeError(applied.from, applied.to)
  const config = TYPES.find(t => t.id === type)!
  const q = useQuery({ queryKey: ['live-report', user?.id, type, filter],
    queryFn: async () => { const data = await LiveApi.report(type, filter); checkOverviewReport(data, type); return data },
    enabled: ready, retry: 1,
  })
  const download = useMutation({
    mutationFn: async (request: { type: ReportType; filter: ReportFilter }) => ({ blob: await LiveApi.exportReport(request.type, request.filter), request }),
    onSuccess: ({ blob, request }) => {
      const url = URL.createObjectURL(blob)
      const anchor = document.createElement('a'); anchor.href = url
      anchor.download = 'bao-cao-' + request.type + '-' + request.filter.from + '.xlsx'
      document.body.appendChild(anchor); anchor.click(); anchor.remove()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    },
  })
  const scope = manager || branchId != null ? branches.find(b => b.id === branchId)?.name ?? 'Chi nhánh của bạn' : 'Toàn hệ thống'
  const dirty = draft.from !== applied.from || draft.to !== applied.to || draft.groupBy !== applied.groupBy || (!manager && draft.branchId !== applied.branchId)
  const data = q.data && !q.error ? q.data : undefined
  const rows = data?.items ?? []
  const quickRange = (value: OverviewPreset) => { const next = { ...applied, ...presetRange(value) }; setPreset(value); setDraft(next); setApplied(next); download.reset() }
  return <div className="live-overview live-reports">
    <header className="overview-heading"><div><span className="overview-eyebrow">SỨ HOTEL · PHÂN TÍCH KINH DOANH</span><h1>Báo cáo</h1><p>Biểu đồ rõ ràng, số liệu theo đúng phạm vi tài khoản.</p></div>
      <div className="overview-heading-actions"><button className="btn" disabled={!ready || q.isFetching} onClick={() => q.refetch()}>Làm mới</button>
        <button className="btn primary" disabled={!ready || !data || q.isFetching || download.isPending} onClick={() => download.mutate({ type, filter })}>{download.isPending ? 'Đang xuất…' : 'Xuất Excel'}</button></div>
    </header>
    <nav className="report-detail-tabs" aria-label="Loại báo cáo">{TYPES.map(t => <button type="button" key={t.id} className={type === t.id ? 'active' : ''} aria-pressed={type === t.id} onClick={() => { setType(t.id); download.reset() }}>{t.label}</button>)}</nav>
    <section className="overview-toolbar" aria-label="Bộ lọc báo cáo">
      <div className="overview-presets">{([{ value: 'month', label: 'Tháng này' }, { value: 'week', label: '7 ngày' }, { value: 'thirty', label: '30 ngày' }] as const).map(p => <button type="button" key={p.value} className={preset === p.value ? 'active' : ''} onClick={() => quickRange(p.value)}>{p.label}</button>)}</div>
      <form className="overview-filters" onSubmit={e => { e.preventDefault(); if (!validation && branches.length) { setApplied(draft); download.reset() } }}>
        <label>Từ ngày<DateField required value={draft.from} onChange={e => { setDraft({ ...draft, from: e.target.value }); setPreset('custom') }} /></label>
        <label>Đến ngày<DateField required value={draft.to} min={draft.from} onChange={e => { setDraft({ ...draft, to: e.target.value }); setPreset('custom') }} /></label>
        <label>Chi nhánh<SelectField aria-label="Chi nhánh báo cáo" disabled={options.isPending || !!options.error || manager} value={manager ? branches[0]?.id ?? '' : draft.branchId ?? ''} onChange={e => setDraft({ ...draft, branchId: e.target.value ? Number(e.target.value) : undefined })}>
          {!manager && <option value="">Toàn hệ thống</option>}{branches.map(b => <option value={b.id} key={b.id}>{b.name}</option>)}
        </SelectField></label>
        <label>Nhóm theo<SelectField value={draft.groupBy} onChange={e => setDraft({ ...draft, groupBy: e.target.value as ReportFilter['groupBy'] })} disabled={type === 'promotions'}><option value="DAY">Ngày</option><option value="WEEK">Tuần</option><option value="MONTH">Tháng</option></SelectField></label>
        <button className="btn primary" disabled={!!validation || !branches.length || !!options.error}>Áp dụng</button>
      </form>
      {validation && <p className="overview-filter-message err" role="alert">{validation}</p>}
      {!validation && dirty && <p className="overview-filter-message" role="status">Bấm Áp dụng để cập nhật số liệu.</p>}
    </section>
    <div className="overview-context"><span><i aria-hidden="true" />{scope} · {applied.from.split('-').reverse().join('/')} – {applied.to.split('-').reverse().join('/')}</span><small>Tiền tệ: VND</small></div>
    {options.isPending && <p role="status">Đang tải phạm vi báo cáo…</p>}
    {options.error && <div className="overview-error" role="alert"><p>{options.error.message}</p><button className="btn" onClick={() => options.refetch()}>Thử lại</button></div>}
    {options.isSuccess && !branches.length && <div className="overview-empty"><b>Chưa có chi nhánh trong phạm vi tài khoản</b></div>}
    {!allowed && <p className="err" role="alert">Chi nhánh đã chọn không còn trong phạm vi tài khoản. Hãy chọn lại bộ lọc.</p>}
    {download.error && <p className="err" role="alert">{download.error.message}</p>}
    {ready && <>
      <section className="overview-kpis" aria-label="Ba chỉ số báo cáo">{config.stats.map(key => <article className="overview-kpi" key={key}><h2>{LABELS[key]}</h2><strong>{q.isPending ? 'Đang tải…' : q.error ? '—' : format(key, metric(data, key))}</strong><p>{key === config.key ? config.label + ' trong kỳ' : 'Theo điều kiện đã áp dụng'}</p></article>)}</section>
      {q.isPending && <div className="overview-loading" role="status">Đang tải báo cáo…</div>}
      {q.error && <div className="overview-error" role="alert"><b>Không tải được báo cáo</b><p>{q.error.message}</p><button className="btn" onClick={() => q.refetch()}>Thử lại</button></div>}
      {data && !data.hasData && <section className="report-detail-empty">
        <div className="report-detail-empty-symbol" aria-hidden="true">↗</div><h2>{type === 'revenue' ? 'Chưa có doanh thu ghi nhận trong kỳ' : type === 'promotions' ? 'Chưa có lượt sử dụng mã ưu đãi' : type === 'occupancy' ? 'Chưa có dữ liệu đêm phòng' : 'Chưa có đơn đặt phòng trong kỳ'}</h2>
        <p>{type === 'revenue' ? 'Đơn đang chờ thanh toán hoặc đã hết hạn không tạo ra doanh thu. Báo cáo ghi nhận theo hóa đơn đã đóng và hoàn tiền.' : 'Thử khoảng thời gian hoặc chi nhánh khác để xem dữ liệu.'}</p>
        {type === 'revenue' && <button className="btn" onClick={() => setType('reservations')}>Xem báo cáo đơn đặt phòng</button>}
      </section>}
      {data && data.hasData && <div className="overview-chart-grid">
        <section className="overview-panel"><div className="overview-panel-heading"><div><h2>{type === 'promotions' ? 'Ưu đãi theo mã khuyến mãi' : config.label + ' theo thời gian'}</h2><p>{config.description}</p></div></div>
          {type === 'promotions' ? <div className="report-promotion-bars">{rows.map(row => {
            const amount = typeof row.discountTotal === 'number' ? row.discountTotal : 0
            const max = Math.max(1, ...rows.map(r => typeof r.discountTotal === 'number' ? r.discountTotal : 0))
            return <div key={String(row.promotionId ?? row.code)}><div><b>{String(row.code)}</b><strong>{format('discountTotal', amount)}</strong></div><p>{String(row.name ?? '')}</p><div className="report-promotion-track" role="img" aria-label={String(row.code) + ': ' + format('discountTotal', amount)}><i style={{ width: Math.max(0, amount / max) * 100 + '%' }} /></div></div>
          })}</div> : <TrendChart key={type + JSON.stringify(filter)} result={data} metricKey={config.key} kind={config.kind} label={LABELS[config.key]} />}
        </section>
        <section className="overview-panel"><div className="overview-panel-heading"><div><h2>{type === 'reservations' ? 'Phân bố trạng thái' : 'Đọc số liệu'}</h2><p>{scope}</p></div></div>
          {type === 'reservations' ? <BookingBreakdown result={data} /> : <><p className="report-detail-explanation">{config.description}</p><dl className="report-detail-facts">{(type === 'revenue' ? ['closedInvoiceCount', 'refundCount', 'adjustmentCount', 'adjustmentTotal'] : type === 'occupancy' ? ['soldRoomNights', 'availableRoomNights'] : ['usageCount', 'reversedUsageCount', 'netRevenue']).map(key => <div key={key}><dt>{LABELS[key]}</dt><dd>{format(key, metric(data, key))}</dd></div>)}</dl></>}
        </section>
      </div>}
      {data && <details className="report-detail-metrics"><summary>Tất cả chỉ số báo cáo</summary><dl>{Object.entries(data.summary).map(([key, value]) => <div key={key}><dt>{LABELS[key] ?? 'Chỉ số bổ sung'}</dt><dd>{format(key, value)}</dd></div>)}</dl></details>}
      {data && data.hasData && rows.length > 0 && <details className="report-detail-table"><summary>Bảng số liệu chi tiết <span>{rows.length} {type === 'promotions' ? 'mã ưu đãi' : 'kỳ'}</span></summary><div className="admin-record-table"><table aria-label="Số liệu báo cáo chi tiết"><thead><tr>{COLUMNS[type].map(key => <th key={key}>{LABELS[key]}</th>)}</tr></thead><tbody>{rows.map((row, i) => <tr key={String(row.periodStart ?? row.promotionId ?? i)}>{COLUMNS[type].map(key => <td key={key}>{format(key, row[key])}</td>)}</tr>)}</tbody></table></div></details>}
    </>}
  </div>
}
