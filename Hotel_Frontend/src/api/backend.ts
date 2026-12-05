import { api } from './client'

export const BACKEND_ENABLED = import.meta.env.VITE_USE_MOCK_AUTH === 'false'
export interface LiveRoom {
  id: string; tenLoaiPhong: string; tongSoPhong: number; giaTienCoBan: number
  sucChua: number; soLuongPhong: number; soDem: number; tongGiaKyO: number
  branchId: number; branchName: string; giaTheoDem: { ngay: string; gia: number }[]
}
export interface SearchCriteria {
  ngayNhan: string; ngayTra: string; soNguoiLon: number; soTreEm: number; soLuongPhong: number; chiNhanhId?: number
}
export interface BookingRequest {
  draft: { branchId: number; checkIn: string; checkOut: string; guestCount: number; items: { roomTypeId: number; quantity: number }[] }
  guest: { fullName: string; email: string; phone: string }
  specialRequests: string; promotionCode: string | null; paymentMode: 'FULL' | 'DEPOSIT' | 'PAY_AT_HOTEL'
}
export interface BookingQuote {
  subtotal: number; total: number; plannedAmount: number; quoteToken: string
  promotion: { valid: boolean; message: string; discount: number }
}
export interface BookingReceipt { code: string; status: string }
export interface BookingDetail {
  reservation: { code: string; branchName: string; checkIn: string; checkOut: string; status: string }
  guest: { fullName: string; email: string; phone: string }
  rooms: { detailId: number; roomTypeId: number; name: string; quantity: number; subtotal: number }[]
  specialRequests: string; actions: string[]
}

export interface PaymentSummary {
  reservationId: number; code: string; reservationStatus: string
  holdExpiresAt: string | null; serverTime: string; expired: boolean
  totalAmount: number; depositAmount: number; paidAmount: number; remainingAmount: number
  confirmationStatus: string | null
  intent: null | { id: string; method: 'QR' | 'CASH'; plan: 'FULL' | 'DEPOSIT'; state: string
    paymentStatus: string; amount: number; qrContent: string | null }
}
export interface CleaningRoom {
  roomId: number; roomNumber: string; floor: number; occupancy: string
  cleaningStatus: 'DIRTY' | 'CLEANING' | 'READY'; version: number; maintained: boolean
}
export interface HousekeepingWorker { id: number; name: string }
export interface HousekeepingAssignment {
  id: number; roomId: number; roomNumber: string; floor: number; occupancy: string
  cleaningStatus: CleaningRoom['cleaningStatus']; version: number; maintained: boolean
  assigneeId: number; assigneeName: string; assignedAt: string; startedAt: string | null
}
export type ReportType = 'revenue' | 'occupancy' | 'reservations' | 'promotions'
export interface ReportFilter {
  from: string; to: string; branchId?: number; groupBy: 'DAY' | 'WEEK' | 'MONTH'
}
export interface ReportResult {
  hasData: boolean; summary: Record<string, number | null>
  items?: Record<string, string | number | boolean | null>[]
}
const reservationPath = (code: string) => '/reservations/' + encodeURIComponent(code)
export const LiveApi = {
  async previewBooking(request: BookingRequest): Promise<BookingQuote> {
    const { data } = await api.post<BookingQuote>('/v1/bookings/preview', request)
    if (!data.promotion.valid) throw new Error(data.promotion.message)
    return data
  },
  async confirmBooking(request: BookingRequest, quoteToken: string, key: string): Promise<BookingReceipt> {
    return (await api.post('/v1/bookings/confirm', { request, quoteToken }, { headers: { 'Idempotency-Key': key } })).data
  },
  async bookingDetail(code: string): Promise<BookingDetail> {
    return (await api.get('/v1/bookings/mine/' + encodeURIComponent(code))).data
  },
  async search(criteria: SearchCriteria): Promise<LiveRoom[]> {
    const { data } = await api.get('/v1/bookings/search', { params: criteria })
    if (typeof data === 'string' && data.startsWith('Không có phòng trống')) return []
    if (!Array.isArray(data) || data.some(r => !r.id?.startsWith('hotel:') || r.tongGiaKyO == null || r.branchId == null))
      throw new Error('Dịch vụ tìm phòng chưa sẵn sàng. Vui lòng thử lại sau.')
    return data
  },
  async hold(room: LiveRoom, criteria: SearchCriteria, key: string): Promise<string> {
    const { data } = await api.post('/v1/bookings/hold', {
      maLoaiPhong: room.id, soLuongPhong: criteria.soLuongPhong,
      ngayNhan: criteria.ngayNhan, ngayTra: criteria.ngayTra,
      soKhach: criteria.soNguoiLon + criteria.soTreEm,
    }, { headers: { 'Idempotency-Key': key } })
    if (typeof data !== 'string' || !data.trim()) throw new Error('Không nhận được mã giữ phòng.')
    return data
  },
  async payment(code: string): Promise<PaymentSummary> {
    return (await api.get(reservationPath(code) + '/payments')).data
  },
  async selectPayment(code: string, method: 'QR' | 'CASH', plan: 'FULL' | 'DEPOSIT'): Promise<PaymentSummary> {
    return (await api.post(reservationPath(code) + '/payments', { method, plan })).data
  },
  async confirmQr(code: string, intent: string): Promise<PaymentSummary> {
    return (await api.post(reservationPath(code) + '/payments/' + encodeURIComponent(intent) + '/confirm-qr')).data
  },
  async cancelHold(code: string): Promise<PaymentSummary> {
    return (await api.post(reservationPath(code) + '/cancel')).data
  },
  async rooms(): Promise<CleaningRoom[]> {
    return (await api.get('/v1/housekeeping/rooms')).data
  },
  async housekeepingWorkers(): Promise<HousekeepingWorker[]> {
    return (await api.get('/v1/housekeeping/rooms/workers')).data
  },
  async housekeepingAssignments(): Promise<HousekeepingAssignment[]> {
    return (await api.get('/v1/housekeeping/rooms/assignments')).data
  },
  async assignHousekeepingRoom(room: CleaningRoom, workerId: number): Promise<void> {
    await api.post('/v1/housekeeping/rooms/' + room.roomId + '/assign', { workerId, expectedVersion: room.version })
  },
  async clean(room: CleaningRoom): Promise<void> {
    if (room.occupancy !== 'VACANT' || room.cleaningStatus === 'READY') throw new Error('Phòng chưa thể chuyển trạng thái dọn.')
    await api.put('/v1/housekeeping/rooms/' + room.roomId + '/cleaning-status', {
      expectedStatus: room.cleaningStatus, expectedVersion: room.version,
      cleaningStatus: room.cleaningStatus === 'DIRTY' ? 'CLEANING' : 'READY',
    })
  },
  async reportOptions(): Promise<{ branches: { id: number; name: string }[] }> {
    return (await api.get('/reports/options')).data
  },
  async report(type: ReportType, filters: ReportFilter): Promise<ReportResult> {
    return (await api.get('/reports/' + type + (type === 'promotions' ? '' : '/by-period'), { params: filters })).data
  },
  async exportReport(type: ReportType, filters: ReportFilter): Promise<Blob> {
    return (await api.get('/reports/export', {
      params: { ...filters, reportType: type, view: type === 'promotions' ? 'promotions' : 'by-period' },
      responseType: 'blob',
    })).data
  },
}
