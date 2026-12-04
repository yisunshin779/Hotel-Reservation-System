import SelectField from '../../components/controls/SelectField'
import DateField from '../../components/controls/DateField'
import { useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { LiveApi } from '../../api/backend'
import type { ReportFilter, ReportType } from '../../api/backend'
import { useAuth } from '../../store/auth'
import { today } from '../../lib'

const TYPES: { id: ReportType; label: string }[] = [
  { id: 'revenue', label: 'Doanh thu' }, { id: 'occupancy', label: 'Công suất' },
  { id: 'reservations', label: 'Đơn đặt phòng' }, { id: 'promotions', label: 'Khuyến mãi' },
]
const LABELS: Record<string, string> = {
  periodStart: 'Ngày bắt đầu', netRevenue: 'Doanh thu thuần', invoiceTotal: 'Tổng hóa đơn',
  refundTotal: 'Hoàn tiền', closedInvoiceCount: 'Hóa đơn đã đóng', refundCount: 'Lần hoàn tiền',
  extrasAmount: 'Phụ thu', roomAmount: 'Tiền phòng', serviceAmount: 'Tiền dịch vụ', discountAmount: 'Giảm giá',
  taxAmount: 'Thuế', totalReservations: 'Tổng số đơn', pendingPaymentCount: 'Chờ thanh toán',
  confirmedCount: 'Đã xác nhận', checkedInCount: 'Đã nhận phòng', checkedOutCount: 'Đã trả phòng',
  cancelledCount: 'Đã hủy', noShowCount: 'Không đến', expiredCount: 'Hết hạn',
  cancellationRate: 'Tỷ lệ hủy (%)', noShowRate: 'Tỷ lệ không đến (%)',
  soldRoomNights: 'Đêm phòng đã bán', availableRoomNights: 'Đêm phòng có thể bán',
  occupancyRate: 'Công suất (%)', usageCount: 'Lượt dùng', reversedUsageCount: 'Lượt hoàn tác',
  discountTotal: 'Tổng giảm giá', promotionId: 'Mã định danh', code: 'Mã', name: 'Tên',
}
const value = (v: unknown) => v == null ? '—' : typeof v === 'number' ? v.toLocaleString('vi-VN') : String(v)
export default function LiveReportsPage() {
  const user = useAuth(s => s.user)
  const [type, setType] = useState<ReportType>('revenue')
  const [filter, setFilter] = useState<ReportFilter>({ from: today().slice(0, 8) + '01', to: today(), groupBy: 'DAY' })
  const valid = !!filter.from && !!filter.to && filter.from <= filter.to
  const options = useQuery({ queryKey: ['report-options', user?.id], queryFn: LiveApi.reportOptions })
  const q = useQuery({ queryKey: ['live-report', user?.id, type, filter],
    queryFn: () => LiveApi.report(type, filter), enabled: valid })
  const download = useMutation({
    mutationFn: () => LiveApi.exportReport(type, filter),
    onSuccess: blob => {
      const url = URL.createObjectURL(blob)
      const anchor = document.createElement('a'); anchor.href = url
      anchor.download = 'bao-cao-' + type + '-' + filter.from + '.xlsx'
      document.body.appendChild(anchor); anchor.click(); anchor.remove()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    },
  })
  const rows = q.data?.items ?? []
  const columns = [...new Set(rows.flatMap(r => Object.keys(r)))].filter(k => k !== 'hasData')
  return <><h1>Báo cáo</h1><p className="mut">Số liệu theo phạm vi tài khoản của bạn. Tiền tệ: VND.</p>
    <div className="sub-tabs">{TYPES.map(t => <button className={'sub-tab ' + (type === t.id ? 'on' : '')} key={t.id} onClick={() => setType(t.id)}>{t.label}</button>)}</div>
    <div className="card grid">
      <label>Từ ngày<DateField value={filter.from} onChange={e => setFilter({ ...filter, from: e.target.value })} /></label>
      <label>Đến ngày<DateField value={filter.to} onChange={e => setFilter({ ...filter, to: e.target.value })} /></label>
      <label>Chi nhánh<SelectField value={filter.branchId ?? ''} onChange={e => setFilter({ ...filter, branchId: e.target.value ? +e.target.value : undefined })}>
        <option value="">Tất cả trong phạm vi</option>{options.data?.branches.map(b => <option value={b.id} key={b.id}>{b.name}</option>)}
      </SelectField></label>
      <label>Nhóm theo<SelectField value={filter.groupBy} onChange={e => setFilter({ ...filter, groupBy: e.target.value as ReportFilter['groupBy'] })}>
        <option value="DAY">Ngày</option><option value="WEEK">Tuần</option><option value="MONTH">Tháng</option>
      </SelectField></label>
      <button className="btn primary" disabled={!valid || !q.data || !!q.error || q.isFetching || download.isPending} onClick={() => download.mutate()}>Xuất Excel</button>
    </div>
    {!valid && <p className="err">Chọn khoảng ngày hợp lệ.</p>}
    {options.error && <p className="err">{options.error.message}</p>}
    {q.isFetching && <p>Đang tải báo cáo...</p>}
    {q.error && <p className="err">{q.error.message}</p>}
    {download.error && <p className="err">{download.error.message}</p>}
    {valid && q.data && !q.error && <>
      {!q.data.hasData && <p>Chưa có dữ liệu trong khoảng đã chọn.</p>}
      <div className="grid">{Object.entries(q.data.summary).map(([k, v]) => <div className="card stat" key={k}>{LABELS[k] ?? k}<div className="price">{value(v)}</div></div>)}</div>
      {!!rows.length && <div className="card wrap"><table><thead><tr>{columns.map(k => <th key={k}>{LABELS[k] ?? k}</th>)}</tr></thead>
        <tbody>{rows.map((r, i) => <tr key={i}>{columns.map(k => <td key={k}>{value(r[k])}</td>)}</tr>)}</tbody></table></div>}
    </>}
  </>
}
