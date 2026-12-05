import { api, ApiError } from './client'
import { useAuth } from '../store/auth'
import type { BookingDetail, BookingQuote, BookingRequest, SearchCriteria } from './backend'

const codePath = (code: string, staff = false) => '/v1/' + (staff ? 'reception/reservations/' : 'bookings/mine/') + encodeURIComponent(code)
export async function get<T>(path: string, params?: object): Promise<T> { return (await api.get<T>(path, { params })).data }
export async function post<T>(path: string, body?: unknown): Promise<T> { return (await api.post<T>(path, body)).data }
export async function put<T>(path: string, body: unknown): Promise<T> { return (await api.put<T>(path, body)).data }
export async function patch<T>(path: string, body: unknown): Promise<T> { return (await api.patch<T>(path, body)).data }

// Preserve the exact request across retries after an ambiguous connection failure.
export async function postOnce<T>(path: string, body: unknown): Promise<T> {
  const storage = 'su-operation-v1:' + useAuth.getState().user?.id + ':' + path + ':' + JSON.stringify(body)
  let key = sessionStorage.getItem(storage)
  if (!key) { key = crypto.randomUUID(); sessionStorage.setItem(storage, key) }
  try {
    const result = await api.post<T>(path, body, { headers: { 'Idempotency-Key': key } })
    sessionStorage.removeItem(storage)
    return result.data
  } catch (error) {
    if (error instanceof ApiError && error.status && error.status >= 400 && error.status < 500 && !error.code?.includes('REQUEST_CONFLICT'))
      sessionStorage.removeItem(storage)
    throw error
  }
}
export interface Page<T> { items: T[]; page: number; pageSize: number; total: number }
export interface Reservation {
  reservationId: number; code: string; branchId: number; branchName: string; checkIn: string; checkOut: string
  status: string; guestCount: number; totalAmount: number; paidAmount: number; refundedAmount: number
}
export interface Detail extends Omit<BookingDetail, 'reservation'> {
  reservation: Reservation
  payments: { id: number; method: string; status: string; amount: number; paidAt: string | null }[]
  refunds: { id: number; paymentId: number; amount: number; status: string; reason: string }[]
  assignments: { roomId: number; roomNumber: string; assignedAt: string; releasedAt: string | null }[]
  services: { id: number; name: string; quantity: number; unitPrice: number; usedAt: string; note: string; voidedAt: string | null }[]
}
export interface StaffItem {
  reservation: Reservation; guest: BookingRequest['guest']; customer: { customerId: number; fullName: string; email: string; phone: string }
  roomTypes: { roomTypeId: number; name: string; quantity: number }[]
}
export interface StaffDetail { detail: Detail; customer: StaffItem['customer']; version: number; readOnly: boolean; collection: { minimumAmount: number; maximumAmount: number } | null }
export interface CancelPreview { code: string; evaluatedAt: string; checkinAt: string; amounts: { fee: number; retained: number; refundTotal: number; refunded: number; pending: number; newRefund: number } }
export interface ChangeTarget { checkIn: string; checkOut: string; guestCount: number; items: { roomTypeId: number; quantity: number }[] }
export interface ChangeQuote { code: string; version: number; target: ChangeTarget; total: number; priceDifference: number; balanceDue: number; refundNew: number; quoteToken: string }
export interface Support { id: number; reservationCode: string; type: string; title: string; content: string; status: string; createdAt: string; resolvedAt: string | null }
export interface Reply { id: number; requestId: number; message: string; createdAt: string }
export interface Branch { id: number; name: string; address: string; city: string; phone: string | null; checkinTime: string; checkoutTime: string; timezone: string; active: boolean; roomCount: number; version: number }
export interface Target {
  kind: 'ROOM' | 'ROOM_TYPE'; id: number; branchId: number; roomTypeId: number; label: string
  active: boolean; today: string; version: number
  floor?: number | null; roomTypeName?: string | null; viewDirection?: string | null
  capacity?: number | null; basePrice?: number | null; areaM2?: number | null
  bedType?: string | null; roomCount?: number; liveStatus?: string
}
export interface TypeDraft { name: string; description: string; capacity: number; basePrice: number; areaM2: number | null; bedType: string; amenities: string; viewDescription: string; images: string[]; expectedVersion?: number }
export interface RoomDraft { roomNumber: string; floor: number | null; roomTypeId: number; viewDirection: string; expectedVersion?: number }
export interface CatalogueDetail { target: Target; roomType: TypeDraft | null; room: RoomDraft | null }
export interface RuleData { name: string; startsOn: string; endsOn: string; nightlyPrice: number; priority: number }
export interface PriceRule { id: number; roomTypeId: number; data: RuleData; status: string; version: number }
export interface PromotionData { code: string; name: string; kind: 'PERCENT' | 'FIXED'; amount: number; maxDiscount: number | null; startsAt: string; endsAt: string; maxUses: number | null; perCustomerLimit: number | null; condition: { minOrder: number; minNights: number; roomTypeIds: number[]; customerScope: string } }
export interface Promotion { id: number; data: PromotionData; status: 'ACTIVE' | 'SUSPENDED'; uses: number; historicalUses: number; version: number }
export interface Service { id: number; branchId: number; name: string; category: string; serviceGroup: string; unit: string; price: number; active: boolean; version: number }
export interface Maintenance { id: number; roomId: number; startsOn: string; endsOn: string; reason: string; active: boolean; version: number }
export interface PublicRoom {
  roomType: { id: number; code: string; branchId: number; branchName: string; name: string; description: string; area: number | null; bedType: string; capacity: number; amenities: string[]; images: string[]; view: string }
  quote: { roomTypeId: number; name: string; available: number; basePrice: number; capacity: number; quantity: number; nights: number; total: number; prices: { date: string; price: number }[]; branchId: number; branchName: string }
  available: boolean; cancellationPolicy: { freeBeforeHours: number; lateFeePercent: number } | null
  reviews: { items: { score: number; content: string; createdAt: string }[]; page: number; pageSize: number; total: number; averageScore: number | null }
}
export interface WalkRequest {
  draft: BookingRequest['draft']; customerId: number | null
  newGuest: (BookingRequest['guest'] & { identityDocument: string }) | null
  contact: BookingRequest['guest'] | null; specialRequests: string; promotionCode: string | null
  paymentMode: BookingRequest['paymentMode']; amountCollected: number; method: 'CASH'; received: boolean; checkInNow: boolean
}
export interface WalkCustomer { id: number; fullName: string; email: string | null; phone: string }
export interface CashRefundTask {
  refundId: number; reservationId: number; paymentId: number; code: string
  branchId: number; branchName: string; guestName: string; guestPhone: string
  reservationStatus: string; source: 'CANCELLATION' | 'CHANGE' | 'NO_SHOW' | 'CHECKOUT' | string; reason: string
  amount: number; status: 'PENDING' | 'DONE' | string; requestedAt: string
  completedAt: string | null; completedBy: string | null
}
export interface CashRefundPage extends Page<CashRefundTask> {
  pendingCount: number; pendingAmount: number; doneCount: number
}
export interface CheckoutRefundContext {
  reservationId: number; code: string; branchId: number; branchName: string
  guestName: string; guestPhone: string; reservationStatus: string
  grossAmount: number; paidAmount: number; refundedAmount: number
  pendingRefundAmount: number; surplusAmount: number; unallocatedSurplus: number
  payments: { paymentId: number; method: string; amount: number; allocatedAmount: number; availableAmount: number; paidAt: string | null }[]
  refunds: { refundId: number; paymentId: number; method: string; amount: number; status: string; reason: string; requestedAt: string; completedAt: string | null; completedBy: string | null }[]
}
export const Ops = {
  detail: (code: string) => get<Detail>(codePath(code)),
  cashRefunds: (params: { page?: number; branchId?: number; status?: string; q?: string }) => get<CashRefundPage>('/v1/reception/refunds', params),
  checkoutRefundContext: (code: string) => get<CheckoutRefundContext>('/v1/reception/refunds/checkout-context', { code }),
  requestCheckoutRefund: (reservationId: number, body: { paymentId: number; amount: number; method: string; idempotencyKey: string; reason: string }) =>
    post<{ id: number; status: string }>('/reservations/' + reservationId + '/checkout/refunds', body),
  confirmCashRefund: (reservationId: number, refundId: number) =>
    post<{ id: number; status: string }>('/reservations/' + reservationId + '/refunds/' + refundId + '/confirm-cash', { cashReturned: true }),
  staffList: (params: object) => get<Page<StaffItem>>('/v1/reception/reservations', params),
  staffDetail: (code: string) => get<StaffDetail>(codePath(code, true)),
  notes: (code: string, expectedVersion: number, specialRequests: string) => patch(codePath(code, true) + '/notes', { expectedVersion, specialRequests }),
  contact: (code: string, expectedVersion: number, data: BookingRequest['guest']) => patch(codePath(code, true) + '/guest-contact', { expectedVersion, ...data }),
  cancellation: (code: string) => get<CancelPreview>(codePath(code) + '/cancellation-preview'),
  staffCancellation: async (code: string) => (await post<{ cancellation: CancelPreview }>(codePath(code, true) + '/cancellation-preview', { waiveFee: false })).cancellation,
  cancel: (code: string, preview: CancelPreview, reason: string, staff = false) => postOnce(codePath(code, staff) + '/cancel', { reason, expectedFee: preview.amounts.fee, expectedRefundTotal: preview.amounts.refundTotal, ...(staff ? { waiveFee: false } : {}) }),
  changePreview: (code: string, target: ChangeTarget, staff = false) => post<ChangeQuote>(codePath(code, staff) + '/change-preview', target),
  change: (code: string, quote: ChangeQuote, staff = false) => postOnce(codePath(code, staff) + '/change', { target: quote.target, expectedVersion: quote.version, quoteToken: quote.quoteToken }),
  support: (code: string) => get<Support[]>(codePath(code) + '/support'),
  createSupport: (code: string, draft: { type: string; title: string; content: string }) => post<Support>(codePath(code) + '/support', draft),
  inbox: (afterId = 0) => get<{ items: Support[]; nextAfterId: number; hasMore: boolean }>('/v1/reception/support-requests', { afterId, limit: 25 }),
  replies: (id: number, staff = false) => get<Reply[]>('/v1/' + (staff ? 'reception/support-requests/' : 'bookings/mine/support/') + id + '/replies'),
  reply: (id: number, message: string) => post('/v1/reception/support-requests/' + id + '/replies', { message }),
  closeSupport: (id: number) => post('/v1/reception/support-requests/' + id + '/close'),
  reopen: (id: number, reason: string) => post('/v1/bookings/mine/support/' + id + '/reopen', { reason }),
  branches: () => get<Branch[]>('/v1/management/branches'),
  targets: (branch: number, kind: 'rooms' | 'room-types') => get<Target[]>('/v1/room-catalogue/branches/' + branch + '/' + kind),
  catalogueDetail: (kind: 'rooms' | 'room-types', id: number) => get<CatalogueDetail>('/v1/room-catalogue/' + kind + '/' + id),
  publicRoom: (id: string, params: SearchCriteria & { reviewPage: number }) => get<PublicRoom>('/v1/room-types/' + encodeURIComponent(id), params),
  prices: (type: number) => get<{ rules: PriceRule[] }>('/v1/management/room-types/' + type + '/seasonal-prices'),
  promotions: () => get<Promotion[]>('/v1/management/promotions'),
  services: (branchId: number) => get<Service[]>('/v1/management/services', { branchId }),
  maintenance: (room: number) => get<{ room: { id: number; number: string; today: string; occupancy: string }; periods: Maintenance[] }>('/v1/maintenance/rooms/' + room),
  walkCustomers: (phone: string, email: string) => get<WalkCustomer[]>('/v1/reception/walk-in/customers', { phone: phone || undefined, email: email || undefined }),
  walkPreview: async (request: WalkRequest) => {
    const quote = await post<BookingQuote>('/v1/reception/walk-in/preview', request)
    if (!quote.promotion.valid) throw new Error(quote.promotion.message)
    return quote
  },
  walkConfirm: (request: WalkRequest, quoteToken: string) => postOnce<{ code: string }>('/v1/reception/walk-in/confirm', { request, quoteToken }),
}
export function download(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob), a = document.createElement('a')
  a.href = url; a.download = name; document.body.appendChild(a); a.click(); a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
