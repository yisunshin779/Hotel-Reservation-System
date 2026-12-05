import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useAuth } from '../store/auth'
export function useActor() { return useAuth(s => s.user)! }
export function useCommand<T, R>(fn: (variables: T) => Promise<R>, done?: (result: R) => void) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: fn,
    onSuccess: result => {
      for (const key of ['operations', 'live-payment', 'booking-detail', 'my-booking-history', 'my-live-reviews', 'reviews', 'live-search', 'stay-payment', 'stay-bill', 'live-housekeeping', 'registration-branches', 'booking-branches'])
        void client.invalidateQueries({ queryKey: [key] })
      done?.(result)
    },
  })
}
export const STATUS: Record<string, string> = { PENDING_PAYMENT: 'Chờ thanh toán', CONFIRMED: 'Đã xác nhận', CHECKED_IN: 'Đang lưu trú', CHECKED_OUT: 'Đã trả phòng', CANCELLED: 'Đã hủy', NO_SHOW: 'Không đến', ACTIVE: 'Đang áp dụng', INACTIVE: 'Ngừng áp dụng', EXPIRED: 'Hết hạn', SUSPENDED: 'Tạm ngưng', NEW: 'Mới gửi', PROCESSING: 'Đang xử lý', RESOLVED: 'Đã giải quyết', PENDING: 'Chờ chi trả', DONE: 'Đã hoàn tiền', REJECTED: 'Đã từ chối' }
export const safeImage = (url: string) => /^https?:\/\//i.test(url) || url.startsWith('/') && !url.startsWith('//') ? url : ''
