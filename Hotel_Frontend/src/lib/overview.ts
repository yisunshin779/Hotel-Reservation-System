import type { ReportResult } from '../api/backend'

export type OverviewPreset = 'month' | 'week' | 'thirty'
export function hotelDate(now = new Date()): string {
  const parts = new Intl.DateTimeFormat('en-GB', { timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(now)
  const part = (name: string) => parts.find(p => p.type === name)?.value ?? ''
  return part('year') + '-' + part('month') + '-' + part('day')
}
export function presetRange(preset: OverviewPreset, end = hotelDate()) {
  if (preset === 'month') return { from: end.slice(0, 8) + '01', to: end }
  const start = new Date(end + 'T00:00:00Z')
  start.setUTCDate(start.getUTCDate() - (preset === 'week' ? 6 : 29))
  return { from: start.toISOString().slice(0, 10), to: end }
}
export function rangeError(from: string, to: string): string {
  const date = (value: string) => /^\d{4}-\d{2}-\d{2}$/.test(value) && Number.isFinite(Date.parse(value + 'T00:00:00Z')) && new Date(value + 'T00:00:00Z').toISOString().slice(0, 10) === value
  if (!date(from) || !date(to)) return 'Vui lòng chọn đủ ngày hợp lệ.'
  if (from > to) return 'Ngày kết thúc phải bằng hoặc sau ngày bắt đầu.'
  const start = new Date(from + 'T00:00:00Z')
  const max = new Date(Date.UTC(start.getUTCFullYear() + 1, start.getUTCMonth(), 1))
  const lastDay = new Date(Date.UTC(max.getUTCFullYear(), max.getUTCMonth() + 1, 0)).getUTCDate()
  max.setUTCDate(Math.min(start.getUTCDate(), lastDay))
  return to > max.toISOString().slice(0, 10) ? 'Khoảng thời gian tối đa là một năm.' : ''
}
export function metric(result: ReportResult | undefined, key: string): number | null {
  const value = result?.summary?.[key]
  return typeof value === 'number' && Number.isFinite(value) ? value : null
}
export function display(value: number | null, kind: 'money' | 'percent' | 'count' = 'count'): string {
  if (value == null || !Number.isFinite(value)) return '—'
  if (kind === 'money') return new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }).format(value)
  return value.toLocaleString('vi-VN', { maximumFractionDigits: kind === 'percent' ? 2 : 0 }) + (kind === 'percent' ? '%' : '')
}
export const BOOKING_STATES = [
  { key: 'pendingPaymentCount', label: 'Chờ thanh toán', color: '#d6a75f' },
  { key: 'confirmedCount', label: 'Đã xác nhận', color: '#946131' },
  { key: 'checkedInCount', label: 'Đang lưu trú', color: '#574332' },
  { key: 'checkedOutCount', label: 'Đã trả phòng', color: '#ae8b60' },
  { key: 'cancelledCount', label: 'Đã hủy / hết hạn', color: '#b86c53' },
  { key: 'noShowCount', label: 'Không đến', color: '#84796e' },
] as const
export function chartExtent(values: (number | null)[], percent = false) {
  const finite = values.filter((v): v is number => v != null && Number.isFinite(v))
  return { min: Math.min(0, ...finite), max: percent ? Math.max(100, ...finite) : Math.max(1, ...finite) }
}

function reportShapeError() { return new Error('Dữ liệu thống kê chưa hợp lệ. Vui lòng tải lại hoặc kiểm tra báo cáo chi tiết.') }
export function checkOverviewReport(value: unknown, type: 'revenue' | 'reservations' | 'occupancy' | 'promotions'): asserts value is ReportResult {
  if (type === 'promotions') {
    if (!value || typeof value !== 'object') throw reportShapeError()
    const data = value as Partial<ReportResult>
    if (typeof data.hasData !== 'boolean' || !data.summary || !Array.isArray(data.items)) throw reportShapeError()
    for (const key of ['usageCount', 'reversedUsageCount', 'discountTotal']) if (typeof data.summary[key] !== 'number' || !Number.isFinite(data.summary[key])) throw reportShapeError()
    for (const row of data.items) if (!row || typeof row.code !== 'string' || typeof row.discountTotal !== 'number' || !Number.isFinite(row.discountTotal)) throw reportShapeError()
    return
  }
  if (!value || typeof value !== 'object') throw reportShapeError()
  const data = value as Partial<ReportResult>
  if (typeof data.hasData !== 'boolean' || !data.summary || typeof data.summary !== 'object' || Array.isArray(data.summary) || !Array.isArray(data.items)) throw reportShapeError()
  const keys = type === 'revenue' ? ['netRevenue'] : type === 'occupancy' ? ['soldRoomNights', 'availableRoomNights', 'occupancyRate'] : ['totalReservations', ...BOOKING_STATES.map(s => s.key), 'cancellationRate']
  for (const key of keys) {
    const n = data.summary[key]
    if (!(n === null && ['occupancyRate', 'cancellationRate'].includes(key)) && (typeof n !== 'number' || !Number.isFinite(n))) throw reportShapeError()
  }
  const seriesKey = type === 'revenue' ? 'netRevenue' : type === 'occupancy' ? 'occupancyRate' : 'totalReservations'
  for (const row of data.items) {
    if (!row || typeof row !== 'object' || typeof row.periodStart !== 'string') throw reportShapeError()
    const n = row[seriesKey]
    if (n !== null && (typeof n !== 'number' || !Number.isFinite(n))) throw reportShapeError()
  }
}
