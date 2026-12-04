import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { get, post, put } from '../api/operations'
import type { Detail } from '../api/operations'
import { ApiError } from '../api/client'
import { Result, State } from './OperationsUI'
import { useActor, useCommand } from '../lib/operations'
import SelectField from './controls/SelectField'
import Stars from './Stars'

interface Review { id: number; roomTypeId: number; score: number; cleanliness: number | null; locationScore: number | null; serviceScore: number | null; amenitiesScore: number | null; content: string }
export default function ReservationReview({ code, detail }: { code: string; detail: Detail }) {
  const user = useActor(), base = '/v1/bookings/mine/' + encodeURIComponent(code) + '/review'
  const query = useQuery({ queryKey: ['operations', user.id, 'reservation-review', code], queryFn: async () => {
    try { return await get<Review>(base) } catch (error) { if (error instanceof ApiError && error.status === 404) return null; throw error }
  } })
  const editable = detail.actions.includes(query.data ? 'EDIT_REVIEW' : 'REVIEW')
  return <section className="card op-page"><h2>Đánh giá kỳ nghỉ</h2><State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
    <button className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Làm mới đánh giá</button>
    {query.data && <div><Stars value={query.data.score} /><p className="op-note">{query.data.content}</p></div>}
    {query.isSuccess && editable && <ReviewForm key={query.data?.id ?? 'new'} base={base} detail={detail} review={query.data || undefined} />}
    {query.isSuccess && !editable && <p>{query.data ? 'Đã hết thời hạn chỉnh sửa đánh giá.' : 'Đơn này chưa đủ điều kiện hoặc đã hết hạn gửi đánh giá.'}</p>}
  </section>
}
function ReviewForm({ base, detail, review }: { base: string; detail: Detail; review?: Review }) {
  const [form, setForm] = useState({ roomTypeId: review?.roomTypeId || detail.rooms[0]?.roomTypeId || 0, score: review?.score || 0, cleanliness: review?.cleanliness ?? null, locationScore: review?.locationScore ?? null, serviceScore: review?.serviceScore ?? null, amenitiesScore: review?.amenitiesScore ?? null, content: review?.content || '' })
  const command = useCommand(() => review ? put(base, form) : post(base, form))
  return <form className="op-form" onSubmit={e => { e.preventDefault(); if (form.score && !command.isPending) command.mutate(undefined) }}>
    <fieldset disabled={command.isPending}><label>Hạng phòng được đánh giá<SelectField value={form.roomTypeId} onChange={e => setForm({ ...form, roomTypeId: +e.target.value })}>{detail.rooms.map(r => <option value={r.roomTypeId} key={r.roomTypeId}>{r.name}</option>)}</SelectField></label>
    <label>Điểm tổng thể<Stars value={form.score} onChange={score => setForm({ ...form, score })} size={32} /></label>
    <div className="op-grid">{([['cleanliness', 'Sạch sẽ'], ['locationScore', 'Vị trí'], ['serviceScore', 'Phục vụ'], ['amenitiesScore', 'Tiện nghi']] as const).map(([key, label]) => <label key={key}>{label}<SelectField value={form[key] ?? ''} onChange={e => setForm({ ...form, [key]: e.target.value ? +e.target.value : null })}><option value="">Không chấm riêng</option>{[1, 2, 3, 4, 5].map(n => <option key={n} value={n}>{n}/5</option>)}</SelectField></label>)}</div>
    <label>Nhận xét<textarea aria-label="Nhận xét" rows={4} maxLength={500} value={form.content} onChange={e => setForm({ ...form, content: e.target.value })} /></label></fieldset>
    <p>Gửi trong 30 ngày sau trả phòng; chỉnh sửa trong 7 ngày kể từ lần gửi đầu tiên.</p><button className="btn primary" disabled={!form.score || command.isPending}>{review ? 'Lưu chỉnh sửa đánh giá' : 'Gửi đánh giá kỳ nghỉ'}</button><Result command={command} message="Đã lưu đánh giá." />
  </form>
}
