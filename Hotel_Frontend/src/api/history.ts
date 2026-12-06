import { api } from './client'
export interface HistoryPage<T> { items: T[]; total: number; page: number; size: number }
export interface RoomHistory {
  reservationId: number; code: string; branchName: string; roomTypeName: string; quantity: number
  checkIn: string; checkOut: string; createdAt: string; reservationStatus: string; paymentStatus: string
  totalAmount: number; paidAmount: number; refundAmount: number; remainingAmount: number; canReview?: boolean
}
export interface ServiceHistory {
  id: string; code: string; amenityId: string; branchId: number; branchName: string; date: string; time: string
  guests: number; note: string; status: string; paymentStatus: string; createdAt: string
  decisionNote: string
}
export interface StaffServiceBooking { booking: ServiceHistory; customerName: string; customerEmail: string }
export const HistoryApi = {
  async rooms(params: { page: number; size: number; search: string; paymentStatus: string; status: string }): Promise<HistoryPage<RoomHistory>> {
    return (await api.get('/v1/bookings/history', { params })).data
  },
  async services(params: { page: number; size: number; search: string; status: string }): Promise<HistoryPage<ServiceHistory>> {
    return (await api.get('/v1/amenity-bookings/mine', { params })).data
  },
  async branches(): Promise<{ id: number; name: string }[]> {
    return (await api.get('/v1/amenity-bookings/options')).data
  },
  async createService(input: { amenityId: string; branchId: number; date: string; time: string; guests: number; note: string }): Promise<ServiceHistory> {
    return (await api.post('/v1/amenity-bookings', input)).data
  },
  async cancelService(id: string): Promise<ServiceHistory> {
    return (await api.post('/v1/amenity-bookings/' + encodeURIComponent(id) + '/cancel')).data
  },
  async staffServices(params: { page: number; size: number; status: string }): Promise<HistoryPage<StaffServiceBooking>> {
    return (await api.get('/v1/amenity-bookings/staff', { params })).data
  },
  async decideService(input: { id: string; action: 'CONFIRM' | 'REJECT' | 'COMPLETE'; note: string }): Promise<ServiceHistory> {
    return (await api.post('/v1/amenity-bookings/staff/' + encodeURIComponent(input.id) + '/decision', { action: input.action, note: input.note })).data
  },
}
