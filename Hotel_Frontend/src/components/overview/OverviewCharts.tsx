import { useId, useState } from 'react'
import type { ReportResult } from '../../api/backend'
import { BOOKING_STATES, chartExtent, display, metric } from '../../lib/overview'

type Kind = 'money' | 'percent' | 'count'
const dayLabel = (date: string) => date.slice(8, 10) + '/' + date.slice(5, 7)
export function TrendChart({ result, metricKey, kind, label }: { result: ReportResult; metricKey: string; kind: Kind; label: string }) {
  const titleId = useId()
  const [active, setActive] = useState<number | null>(null)
  const points = (result.items ?? []).filter(row => typeof row.periodStart === 'string').map(row => ({
    date: String(row.periodStart), value: typeof row[metricKey] === 'number' && Number.isFinite(row[metricKey]) ? row[metricKey] as number : null,
  }))
  if (!result.hasData || !points.some(p => p.value != null)) return <div className="overview-empty"><span aria-hidden="true">↗</span><b>Chưa có dữ liệu {label.toLowerCase()}</b><p>Thử khoảng thời gian hoặc chi nhánh khác.</p></div>
  const width = 640, height = 260, left = 66, right = 18, top = 16, bottom = 42
  const plotWidth = width - left - right, plotHeight = height - top - bottom
  const extent = chartExtent(points.map(p => p.value), kind === 'percent')
  const y = (value: number) => top + plotHeight * (1 - (value - extent.min) / (extent.max - extent.min))
  const x = (index: number) => left + plotWidth * (index + 0.5) / points.length
  const line = points.map((point, index) => {
    if (point.value == null) return ''
    const command = points[index - 1]?.value != null ? 'L' : 'M'
    return command + x(index) + ',' + y(point.value)
  }).join(' ')
  const chosen = active == null ? null : points[active]
  return <div className="overview-trend">
    <svg viewBox={'0 0 ' + width + ' ' + height} role="img" aria-labelledby={titleId}>
      <title id={titleId}>{label} theo thời gian. Di chuột hoặc dùng phím Tab để xem số liệu.</title>
      {[0, 0.5, 1].map(fraction => {
        const value = extent.min + fraction * (extent.max - extent.min)
        return <g key={fraction}><line x1={left} x2={width - right} y1={y(value)} y2={y(value)} className="overview-gridline" /><text x={left - 10} y={y(value) + 4} textAnchor="end">{kind === 'percent' ? display(value, 'percent') : new Intl.NumberFormat('vi-VN', { notation: 'compact', maximumFractionDigits: 1 }).format(value)}</text></g>
      })}
      {kind !== 'count' && <path d={line} fill="none" stroke="#a7672a" strokeWidth="3" strokeLinejoin="round" strokeLinecap="round" />}
      {points.map((point, index) => <g key={point.date}>
        {(index === 0 || index === points.length - 1 || index % Math.max(1, Math.ceil(points.length / 5)) === 0) && <text x={x(index)} y={height - 12} textAnchor="middle">{dayLabel(point.date)}</text>}
        {point.value != null && <g className="overview-chart-point" tabIndex={0} role="img"
          aria-label={point.date + ': ' + display(point.value, kind)}
          onFocus={() => setActive(index)} onBlur={() => setActive(null)}
          onMouseEnter={() => setActive(index)} onMouseLeave={() => setActive(null)}>
          <title>{point.date + ': ' + display(point.value, kind)}</title>
          <rect x={left + plotWidth * index / points.length} y={top} width={plotWidth / points.length} height={plotHeight} fill="transparent" />
          {kind === 'count' ? <rect x={x(index) - Math.min(16, plotWidth / points.length * 0.32)} y={Math.min(y(0), y(point.value))}
            width={Math.min(32, plotWidth / points.length * 0.64)} height={Math.max(2, Math.abs(y(0) - y(point.value)))} rx="3" fill={active === index ? '#71431f' : '#b57b40'} />
            : <circle cx={x(index)} cy={y(point.value)} r={active === index ? 6 : 3} fill="#a7672a" stroke="#fffaf3" strokeWidth="2" />}
        </g>}
      </g>)}
    </svg>
    <p className="overview-point-value">{chosen ? <><b>{dayLabel(chosen.date)}</b><span>{label}: <strong>{display(chosen.value, kind)}</strong></span></> : <span>{kind === 'money' ? 'Đơn vị: VND. ' : ''}Di chuột hoặc chọn điểm dữ liệu bằng phím Tab để xem chi tiết.</span>}</p>
  </div>
}
export function BookingBreakdown({ result }: { result: ReportResult }) {
  const total = metric(result, 'totalReservations')
  const values = BOOKING_STATES.map(state => ({ ...state, value: metric(result, state.key) }))
  if (!result.hasData || total == null || total <= 0) return <div className="overview-empty"><span aria-hidden="true">◌</span><b>Chưa có đơn đặt phòng</b><p>Các trạng thái sẽ xuất hiện khi có đơn trong khoảng đã chọn.</p></div>
  const radius = 69, circumference = 2 * Math.PI * radius
  return <div className="overview-breakdown">
    <svg viewBox="0 0 180 180" role="img" aria-label={display(total) + ' đơn đặt phòng. ' + values.map(v => v.label + ': ' + display(v.value)).join(', ')}>
      <circle cx="90" cy="90" r={radius} fill="none" stroke="#eee5d9" strokeWidth="20" />
      {values.map((state, index) => {
        const value = Math.max(0, state.value ?? 0), length = value / total * circumference
        const offset = values.slice(0, index).reduce((sum, previous) => sum + Math.max(0, previous.value ?? 0), 0) / total * circumference
        return value > 0 ? <circle key={state.key} cx="90" cy="90" r={radius} fill="none" stroke={state.color} strokeWidth="20"
          strokeDasharray={length + ' ' + (circumference - length)} strokeDashoffset={-offset} transform="rotate(-90 90 90)"><title>{state.label + ': ' + display(value)}</title></circle> : null
      })}
      <text x="90" y="89" textAnchor="middle" className="overview-donut-total">{display(total)}</text>
      <text x="90" y="111" textAnchor="middle" className="overview-donut-caption">đơn đặt phòng</text>
    </svg>
    <ul>{values.map(state => <li key={state.key}><span><i style={{ background: state.color }} />{state.label}</span><b>{display(state.value)}</b></li>)}</ul>
  </div>
}
