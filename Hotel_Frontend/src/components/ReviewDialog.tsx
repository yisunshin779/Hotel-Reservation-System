import { useEffect, useRef, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { ReviewApi } from '../api/hotel'
import Stars from './Stars'
import './ReviewDialog.css'

const LABELS = ['', 'Rất tệ', 'Chưa tốt', 'Bình thường', 'Tốt', 'Tuyệt vời']
interface Props { reservationId: string; code: string; roomTypeName: string; onClose: () => void }
export default function ReviewDialog({ reservationId, code, roomTypeName, onClose }: Props) {
  const client = useQueryClient()
  const dialog = useRef<HTMLDialogElement>(null)
  const [rating, setRating] = useState(0)
  const [comment, setComment] = useState('')
  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null
    const node = dialog.current!
    node.showModal()
    return () => { node.close(); previous?.focus() }
  }, [])
  const send = useMutation({
    mutationFn: () => ReviewApi.create(reservationId, rating, comment.trim()),
    onSuccess: () => {
      for (const key of ['my-reservations', 'my-booking-history', 'my-live-reviews', 'reviews', 'room-reviews']) {
        client.invalidateQueries({ queryKey: [key] })
      }
      onClose()
    },
  })
  return <dialog ref={dialog} className="su-review-dialog" aria-labelledby="review-title"
    onCancel={event => { event.preventDefault(); if (!send.isPending) onClose() }}
    onClick={event => {
      if (event.target !== event.currentTarget || send.isPending) return
      const rect = event.currentTarget.getBoundingClientRect()
      if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) onClose()
    }}>
    <form onSubmit={event => { event.preventDefault(); if (rating && !send.isPending) send.mutate() }}>
      <div className="su-review-heading"><div><span className="su-review-eyebrow">TRẢI NGHIỆM CỦA BẠN</span><h2 id="review-title">Kỳ nghỉ vừa rồi thế nào?</h2></div>
        <button type="button" className="btn" aria-label="Đóng đánh giá" disabled={send.isPending} onClick={onClose}>✕</button></div>
      <p className="su-review-stay">{roomTypeName}<br /><small>Mã đơn: {code}</small></p>
      <fieldset className="su-review-rating" disabled={send.isPending}><legend>Mức độ hài lòng của bạn</legend>
        <Stars value={rating} onChange={setRating} size={36} />
        <p aria-live="polite">{rating ? LABELS[rating] : 'Chọn từ 1 đến 5 sao'}</p>
      </fieldset>
      <label htmlFor="review-comment">Chia sẻ nhận xét <span className="mut">(không bắt buộc)</span></label>
      <textarea id="review-comment" rows={5} maxLength={500} disabled={send.isPending} value={comment}
        onChange={event => setComment(event.target.value)} placeholder="Bạn thích điều gì? Khách sạn có thể cải thiện điều gì?" />
      <div className="su-review-count">{comment.length}/500 ký tự</div>
      <p className="su-review-help">Nhận xét của bạn được gửi tới khách sạn để cải thiện dịch vụ. Mỗi kỳ nghỉ được gửi một đánh giá.</p>
      {send.error && <p className="err" role="alert">{send.error.message}</p>}
      <div className="su-review-actions"><button type="button" className="btn" disabled={send.isPending} onClick={onClose}>Để sau</button>
        <button type="submit" className="btn primary" disabled={!rating || send.isPending}>{send.isPending ? 'Đang gửi...' : 'Gửi đánh giá'}</button></div>
    </form>
  </dialog>
}
