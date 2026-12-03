import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { RoleRequestsApi, USE_MOCK_AUTH } from '../../api/hotel'
import { roleLabel } from '../../components/RoleChoice'

export default function RoleRequests() {
  const client = useQueryClient()
  const [notes, setNotes] = useState<Record<string,string>>({})
  const [showHistory, setShowHistory] = useState(false)
  const requests = useQuery({ queryKey: ['role-requests'], queryFn: RoleRequestsApi.list, enabled: !USE_MOCK_AUTH })
  const review = useMutation({
    mutationFn: ({ id, approve }: { id: string; approve: boolean }) =>
      RoleRequestsApi.review(id, approve, notes[id] ?? ''),
    onSuccess: () => { client.invalidateQueries({ queryKey: ['role-requests'] }); client.invalidateQueries({ queryKey: ['admin-accounts'] }) },
  })
  if (USE_MOCK_AUTH) return null
  const pending = (requests.data ?? []).filter(r => r.status === 'PENDING')
  const shown = showHistory ? requests.data ?? [] : pending
  return <section aria-label="Yêu cầu đăng ký vai trò">
    <h2>Yêu cầu đăng ký vai trò {pending.length > 0 && <span>({pending.length})</span>}</h2>
    <p className="mut">Kiểm tra thông tin công tác và chi nhánh trước khi duyệt. Tài khoản phải xác thực email để được cấp quyền.</p>
    <button type="button" className="btn" onClick={() => setShowHistory(!showHistory)}>
      {showHistory ? 'Chỉ hiện yêu cầu chờ duyệt' : 'Xem cả lịch sử duyệt'}
    </button>
    {requests.isLoading && <p>Đang tải yêu cầu...</p>}
    {requests.error && <p className="err">{(requests.error as Error).message}</p>}
    {review.error && <p className="err" role="alert">{(review.error as Error).message}</p>}
    {review.isSuccess && <p className="ok-msg" role="status">Đã xử lý yêu cầu.</p>}
    {!requests.isLoading && !requests.error && shown.length === 0 && <p className="mut">Chưa có yêu cầu {showHistory ? '' : 'chờ duyệt'}.</p>}
    <div className="role-request-list">{shown.map(r => <article key={r.accountId}>
      <b>{r.fullName} — {roleLabel(r.requestedRole)}</b>
      <p>{r.email} · {r.phone}</p>
      <p>Chi nhánh: {r.branchName ?? 'Toàn hệ thống'} · {r.emailVerified ? 'Đã xác thực email' : 'Chưa xác thực email'}</p>
      <p>Thông tin công tác: {r.reason}</p>
      <p>Trạng thái: {r.status === 'PENDING' ? 'Chờ duyệt' : r.status === 'APPROVED' ? 'Đã duyệt' : 'Đã từ chối'}</p>
      {r.reviewNote && <p>Ghi chú xử lý: {r.reviewNote}</p>}
      {r.status === 'PENDING' && <>
        <label>Ghi chú / lý do từ chối
          <textarea maxLength={500} value={notes[r.accountId] ?? ''} rows={2}
            onChange={e => setNotes({ ...notes, [r.accountId]: e.target.value })}
            aria-label={'Ghi chú cho ' + r.email} />
        </label>
        <div className="actions">
          <button className="btn primary" disabled={review.isPending || !r.emailVerified}
            onClick={() => { if (confirm('Cấp quyền ' + roleLabel(r.requestedRole) + ' cho ' + r.email + '?')) review.mutate({ id: r.accountId, approve: true }) }}>Duyệt cấp quyền</button>
          <button className="btn" disabled={review.isPending || !notes[r.accountId]?.trim()}
            onClick={() => { if (confirm('Từ chối yêu cầu của ' + r.email + '?')) review.mutate({ id: r.accountId, approve: false }) }}>Từ chối</button>
        </div>
      </>}
    </article>)}</div>
  </section>
}
