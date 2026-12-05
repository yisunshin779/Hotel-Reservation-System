import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQueries, useQuery } from '@tanstack/react-query'
import { LiveApi } from '../../api/backend'
import type { ReportFilter } from '../../api/backend'
import { useAuth } from '../../store/auth'
import DateField from '../../components/controls/DateField'
import SelectField from '../../components/controls/SelectField'
import { BookingBreakdown, TrendChart } from '../../components/overview/OverviewCharts'
import { checkOverviewReport, display, hotelDate, metric, presetRange, rangeError } from '../../lib/overview'
import type { OverviewPreset } from '../../lib/overview'
import './OverviewPage.css'

type Trend = 'reservations' | 'revenue' | 'occupancy'
const TRENDS = {
  reservations: { title: 'Đơn đặt phòng', key: 'totalReservations', kind: 'count' as const },
  revenue: { title: 'Doanh thu thuần', key: 'netRevenue', kind: 'money' as const },
  occupancy: { title: 'Công suất phòng', key: 'occupancyRate', kind: 'percent' as const },
}
function ChartState({ pending, error, retry }: { pending: boolean; error: Error | null; retry: () => void }) {
  if (pending) return <div className="overview-loading" role="status">Đang tải số liệu…</div>
  if (error) return <div className="overview-error" role="alert"><b>Không tải được số liệu</b><p>{error.message}</p><button className="btn" onClick={retry}>Thử lại</button></div>
  return null
}
export default function LiveOverviewPage() {
  const user = useAuth(s => s.user)
  const manager = user?.role === 'manager'
  const [applied, setApplied] = useState(() => ({ ...presetRange('month'), branchId: undefined as number | undefined }))
  const [draft, setDraft] = useState(applied)
  const [preset, setPreset] = useState<OverviewPreset | 'custom'>('month')
  const [trend, setTrend] = useState<Trend>('reservations')
  const options = useQuery({ queryKey: ['report-options', user?.id], queryFn: LiveApi.reportOptions })
  const branches = options.data?.branches ?? []
  const branchId = manager ? branches[0]?.id : applied.branchId
  const allowed = branchId == null || branches.some(b => b.id === branchId)
  const filterError = rangeError(draft.from, draft.to)
  const days = (Date.parse(applied.to) - Date.parse(applied.from)) / 86400000 + 1
  const filter: ReportFilter = { from: applied.from, to: applied.to, branchId, groupBy: days <= 45 ? 'DAY' : days <= 180 ? 'WEEK' : 'MONTH' }
  const ready = options.isSuccess && branches.length > 0 && allowed && !rangeError(applied.from, applied.to)
  const [revenue, reservations, occupancy] = useQueries({ queries: (['revenue', 'reservations', 'occupancy'] as const).map(type => ({
    queryKey: ['overview-report', user?.id, type, filter], queryFn: async () => { const result = await LiveApi.report(type, filter); checkOverviewReport(result, type); return result },
    enabled: ready, refetchInterval: 60000, retry: 1,
  })) })
  const busy = options.isFetching || [revenue, reservations, occupancy].some(q => q.isFetching)
  const queries = { revenue, reservations, occupancy }
  const selected = queries[trend]
  const current = TRENDS[trend]
  const scope = manager || branchId != null ? branches.find(b => b.id === branchId)?.name ?? 'Chi nhánh của bạn' : 'Toàn hệ thống'
  const dirty = draft.from !== applied.from || draft.to !== applied.to || (!manager && draft.branchId !== applied.branchId)
  const updated = Math.min(...[revenue, reservations, occupancy].map(q => q.dataUpdatedAt || Infinity))
  const refresh = () => { void options.refetch(); if (ready) for (const q of [revenue, reservations, occupancy]) void q.refetch() }
  const quickRange = (value: OverviewPreset) => {
    const next = { ...presetRange(value), branchId: applied.branchId }
    setPreset(value); setDraft(next); setApplied(next)
  }
  const stats: { title: string; query: typeof revenue; key: string; kind: 'money' | 'count' | 'percent'; hint: string }[] = [
    { title: 'Doanh thu thuần', query: revenue, key: 'netRevenue', kind: 'money', hint: 'Theo hóa đơn đã đóng và hoàn tiền' },
    { title: 'Đơn đặt phòng', query: reservations, key: 'totalReservations', kind: 'count', hint: 'Số đơn được tạo trong khoảng đã chọn' },
    { title: 'Công suất phòng', query: occupancy, key: 'occupancyRate', kind: 'percent', hint: 'Đêm phòng đã bán / đêm phòng có thể bán' },
  ]
  return <div className="live-overview">
    <header className="overview-heading">
      <div><span className="overview-eyebrow">SỨ HOTEL · {manager ? 'ĐIỀU HÀNH CHI NHÁNH' : 'ĐIỀU HÀNH HỆ THỐNG'}</span><h1>Tổng quan</h1><p>Theo dõi tình hình kinh doanh trong cùng một màn hình.</p></div>
      <div className="overview-heading-actions"><button type="button" className="btn" disabled={busy} onClick={refresh}>{busy ? 'Đang cập nhật…' : 'Làm mới'}</button><Link className="btn primary" to="/dashboard/reports">Báo cáo chi tiết</Link></div>
    </header>
    <section className="overview-toolbar" aria-label="Bộ lọc tổng quan">
      <div className="overview-presets" role="group" aria-label="Khoảng thời gian nhanh">
        {([{ value: 'month', label: 'Tháng này' }, { value: 'week', label: '7 ngày' }, { value: 'thirty', label: '30 ngày' }] as const).map(p => <button type="button" key={p.value} className={preset === p.value ? 'active' : ''} aria-pressed={preset === p.value} onClick={() => quickRange(p.value)}>{p.label}</button>)}
      </div>
      <form className="overview-filters" onSubmit={e => { e.preventDefault(); if (!filterError && branches.length > 0) setApplied(draft) }}>
        <label>Từ ngày<DateField required value={draft.from} onChange={e => { setDraft({ ...draft, from: e.target.value }); setPreset('custom') }} /></label>
        <label>Đến ngày<DateField required value={draft.to} min={draft.from} onChange={e => { setDraft({ ...draft, to: e.target.value }); setPreset('custom') }} /></label>
        <label>Chi nhánh<SelectField value={manager ? branches[0]?.id ?? '' : draft.branchId ?? ''} disabled={options.isPending || !!options.error || manager} aria-label="Chi nhánh tổng quan"
          onChange={e => setDraft({ ...draft, branchId: e.target.value ? Number(e.target.value) : undefined })}>
          {!manager && <option value="">Toàn hệ thống</option>}
          {branches.map(b => <option key={b.id} value={b.id}>{b.name}</option>)}
        </SelectField></label>
        <button className="btn primary" disabled={!!filterError || !branches.length || !!options.error}>Áp dụng</button>
      </form>
      {filterError && <p className="overview-filter-message err" role="alert">{filterError}</p>}
      {!filterError && dirty && <p className="overview-filter-message" role="status">Bấm Áp dụng để xem số liệu theo điều kiện mới.</p>}
    </section>
    <div className="overview-context"><span><i aria-hidden="true" />{scope} · {applied.from.split('-').reverse().join('/')} – {applied.to.split('-').reverse().join('/')}</span>
      {Number.isFinite(updated) && <small>Cập nhật {new Date(updated).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })}</small>}
    </div>
    {options.isPending && <p role="status">Đang xác định phạm vi chi nhánh…</p>}
    {options.error && <div className="overview-error" role="alert"><p>Chưa tải được phạm vi báo cáo: {options.error.message}</p><button className="btn" onClick={() => options.refetch()}>Thử lại</button></div>}
    {options.isSuccess && !branches.length && <div className="overview-empty"><b>Chưa có chi nhánh trong phạm vi tài khoản</b><p>Kiểm tra cấu hình chi nhánh trước khi xem thống kê.</p></div>}
    {!allowed && <p className="err" role="alert">Chi nhánh đã chọn không còn trong phạm vi tài khoản. Hãy chọn lại chi nhánh.</p>}
    {ready && <>
      <section className="overview-kpis" aria-label="Ba chỉ số chính">
        {stats.map(stat => <article key={stat.key} className="overview-kpi">
          <h2>{stat.title}</h2><strong>{stat.query.isPending ? 'Đang tải…' : stat.query.error ? '—' : display(metric(stat.query.data, stat.key), stat.kind)}</strong>
          <p>{stat.query.error ? 'Chưa tải được chỉ số này' : stat.hint}</p>
        </article>)}
      </section>
      <div className="overview-chart-grid">
        <section className="overview-panel" aria-labelledby="overview-trend-title">
          <div className="overview-panel-heading"><div><h2 id="overview-trend-title">Xu hướng theo thời gian</h2><p>{filter.groupBy === 'DAY' ? 'Theo ngày' : filter.groupBy === 'WEEK' ? 'Theo tuần' : 'Theo tháng'} · {scope}</p></div></div>
          <div className="overview-chart-tabs" role="group" aria-label="Chỉ số biểu đồ">
            {(Object.keys(TRENDS) as Trend[]).map(type => <button type="button" key={type} aria-pressed={trend === type} className={trend === type ? 'active' : ''} onClick={() => setTrend(type)}>{TRENDS[type].title}</button>)}
          </div>
          <ChartState pending={selected.isPending} error={selected.error} retry={() => { void selected.refetch() }} />
          {selected.data && !selected.error && <TrendChart key={trend + JSON.stringify(filter)} result={selected.data} metricKey={current.key} kind={current.kind} label={current.title} />}
          {selected.data && !selected.error && selected.data.hasData && <details className="overview-data"><summary>Xem số liệu theo kỳ</summary><div><table><thead><tr><th>Kỳ</th><th>{current.title}</th></tr></thead><tbody>{(selected.data.items ?? []).map(row => <tr key={String(row.periodStart)}><td>{String(row.periodStart).split('-').reverse().join('/')}</td><td>{display(typeof row[current.key] === 'number' ? row[current.key] as number : null, current.kind)}</td></tr>)}</tbody></table></div></details>}
        </section>
        <section className="overview-panel" aria-labelledby="overview-status-title">
          <div className="overview-panel-heading"><div><h2 id="overview-status-title">Trạng thái đặt phòng</h2><p>Tính theo các đơn được tạo trong kỳ</p></div></div>
          <ChartState pending={reservations.isPending} error={reservations.error} retry={() => { void reservations.refetch() }} />
          {reservations.data && !reservations.error && <BookingBreakdown result={reservations.data} />}
          {reservations.data && !reservations.error && <p className="overview-panel-note">Tỷ lệ hủy: <b>{display(metric(reservations.data, 'cancellationRate'), 'percent')}</b></p>}
        </section>
      </div>
      <p className="overview-footnote">Doanh thu không được suy ra từ số tiền đặt phòng chưa thanh toán. Công suất tính theo đêm phòng trong kỳ, không phải số phòng đang có khách tại thời điểm hiện tại.</p>
    </>}
    <span className="overview-sr-only">Ngày hiện tại của khách sạn: {hotelDate()}</span>
  </div>
}
