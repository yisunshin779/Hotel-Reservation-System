import { useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Ops } from '../../api/operations'
import type { CashRefundTask, CheckoutRefundContext } from '../../api/operations'
import { RoleRequestsApi } from '../../api/hotel'
import AdminRecordsTable from '../../components/AdminRecordsTable'
import SelectField from '../../components/controls/SelectField'
import { Badge, Pager, Result, State } from '../../components/OperationsUI'
import { useActor, useCommand } from '../../lib/operations'
import { vnd } from '../../lib'

const SOURCE_LABEL: Record<string, string> = {
  CANCELLATION: 'Hủy đặt phòng',
  CHANGE: 'Đổi đặt phòng',
  NO_SHOW: 'Khách không đến',
  CHECKOUT: 'Trả phòng dư tiền',
}

const METHOD_LABEL: Record<string, string> = {
  CASH: 'Tiền mặt',
  MOCK_QR: 'Chuyển khoản QR',
  MOCK_CARD: 'Thẻ',
}

function fmtTime(iso: string | null | undefined) {
  if (!iso) return '—'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' })
}

export default function LiveRefundsPage() {
  const user = useActor()
  const [params, setParams] = useSearchParams()
  const initialCode = params.get('code')?.trim() || ''

  const [form, setForm] = useState({ status: 'PENDING', branchId: '', q: '' })
  const [filter, setFilter] = useState({ status: 'PENDING', branchId: '', q: '', page: 1 })
  const [lookupDraft, setLookupDraft] = useState(initialCode)
  const [lookupCode, setLookupCode] = useState(initialCode)
  const [showLookup, setShowLookup] = useState(Boolean(initialCode))

  const branches = useQuery({ queryKey: ['registration-branches'], queryFn: RoleRequestsApi.branches })
  const assignedBranchName = user.branchId
    ? branches.data?.find(b => String(b.id) === String(user.branchId))?.name
    : undefined

  const query = useQuery({
    queryKey: ['operations', user.id, 'cash-refunds', filter],
    queryFn: () => Ops.cashRefunds({
      page: filter.page,
      status: filter.status,
      branchId: user.role === 'admin' && filter.branchId ? Number(filter.branchId) : undefined,
      q: filter.q.trim() || undefined,
    }),
  })

  const openLookupFor = (code: string) => {
    setLookupDraft(code)
    setLookupCode(code)
    setShowLookup(true)
    setParams(code ? { code } : {})
  }

  const roleDesc = user.role === 'admin'
    ? 'Quản trị toàn hệ thống · Theo dõi theo chi nhánh, lập phiếu hoàn dư và xác nhận chi trả tiền mặt thực tế.'
    : user.role === 'manager'
      ? `Quản lý chi nhánh${assignedBranchName ? ' · ' + assignedBranchName : ''} · Kiểm soát, lập phiếu hoàn chênh lệch và xác nhận chi trả tiền mặt.`
      : `Lễ tân chi nhánh${assignedBranchName ? ' · ' + assignedBranchName : ''} · Đối chiếu chứng từ và xác nhận sau khi đã trả đủ tiền mặt cho khách.`

  const hasActiveFilter = filter.status !== 'PENDING' || filter.branchId !== '' || filter.q !== ''

  return (
    <div className="op-page">
      <header>
        <h1>Hoàn tiền mặt</h1>
        <p>{roleDesc}</p>
        <div className="op-actions">
          <button type="button" className="btn primary" onClick={() => setShowLookup(v => !v)}>
            {showLookup ? 'Ẩn tra cứu & hoàn dư theo đơn' : 'Tra cứu đơn / Hoàn tiền dư trả phòng'}
          </button>
          <button type="button" className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>
            {query.isFetching ? 'Đang làm mới…' : 'Làm mới'}
          </button>
        </div>
      </header>

      {query.data && (
        <div className="grid">
          <div className="stat">
            <span>Khoản chờ chi trả</span>
            <b className="price">{query.data.pendingCount ?? 0}</b>
            <p className="op-note">Khoản tiền mặt cần trả tại quầy</p>
          </div>
          <div className="stat">
            <span>Tổng tiền mặt chờ hoàn</span>
            <b className="price">{vnd(query.data.pendingAmount ?? 0)}</b>
            <p className="op-note">Tính trên các phiếu đang chờ chi trả</p>
          </div>
          <div className="stat">
            <span>Đã hoàn tất chi trả</span>
            <b className="price">{query.data.doneCount ?? 0}</b>
            <p className="op-note">Đã xác nhận trả tiền mặt cho khách</p>
          </div>
        </div>
      )}

      {showLookup && (
        <section className="card op-form" aria-label="Tra cứu đơn và hoàn tiền dư khi trả phòng">
          <div className="op-actions" style={{ justifyContent: 'space-between' }}>
            <div>
              <h2>Tra cứu đơn & Lập phiếu hoàn tiền dư khi trả phòng</h2>
              <p className="op-note">Nhập mã đơn đặt phòng thuộc phạm vi quản lý để kiểm tra công nợ, tạo phiếu hoàn tiền chênh lệch hoặc xác nhận chi trả tiền mặt.</p>
            </div>
          </div>
          <form className="op-actions" onSubmit={e => { e.preventDefault(); const c = lookupDraft.trim(); if (c) openLookupFor(c) }}>
            <label style={{ flex: 1, minWidth: 220 }}>
              Mã đơn đặt phòng
              <input required placeholder="Ví dụ: RES-..." value={lookupDraft} onChange={e => setLookupDraft(e.target.value)} />
            </label>
            <button className="btn primary" disabled={!lookupDraft.trim()}>Kiểm tra đơn</button>
            {lookupCode && (
              <button type="button" className="btn" onClick={() => { setLookupDraft(''); setLookupCode(''); setParams({}) }}>
                Xóa mã
              </button>
            )}
          </form>
          {lookupCode && <CheckoutRefundWorkbench key={user.id + ':' + lookupCode} code={lookupCode} canOpenReservation={user.role !== 'manager'} />}
        </section>
      )}

      <form className="card op-form" onSubmit={e => {
        e.preventDefault()
        const next = { ...form, page: 1 }
        if (JSON.stringify(filter) === JSON.stringify(next)) void query.refetch()
        else setFilter(next)
      }}>
        <div className="op-grid">
          <label>
            Trạng thái khoản hoàn
            <SelectField value={form.status} onChange={e => setForm({ ...form, status: e.target.value })}>
              <option value="PENDING">Chờ chi trả</option>
              <option value="DONE">Đã hoàn tiền</option>
              <option value="ALL">Tất cả</option>
            </SelectField>
          </label>
          {user.role === 'admin' && (
            <label>
              Chi nhánh
              <SelectField value={form.branchId} onChange={e => setForm({ ...form, branchId: e.target.value })}>
                <option value="">Toàn hệ thống</option>
                {branches.data?.map(b => <option key={b.id} value={b.id}>{b.name}</option>)}
              </SelectField>
            </label>
          )}
          <label>
            Tìm theo mã đơn / khách hàng
            <input placeholder="Mã đơn, họ tên hoặc SĐT…" value={form.q} onChange={e => setForm({ ...form, q: e.target.value })} />
          </label>
        </div>
        <div className="op-actions">
          <button className="btn primary" disabled={query.isFetching}>Lọc danh sách</button>
          {hasActiveFilter && (
            <button type="button" className="btn" onClick={() => {
              const reset = { status: 'PENDING', branchId: '', q: '' }
              setForm(reset)
              setFilter({ ...reset, page: 1 })
            }}>
              Đặt lại bộ lọc
            </button>
          )}
        </div>
      </form>

      <State pending={query.isPending} error={query.error} retry={() => query.refetch()} />

      <AdminRecordsTable
        label={filter.status === 'DONE' ? 'Lịch sử hoàn tiền mặt đã chi trả' : filter.status === 'ALL' ? 'Danh sách toàn bộ khoản hoàn tiền mặt' : 'Khoản hoàn tiền mặt chờ chi trả'}
        headings={['Mã đơn & Khách', 'Chi nhánh', 'Nguồn & Lý do', 'Số tiền mặt', 'Thời gian xử lý', 'Trạng thái', 'Thao tác']}
        count={query.data?.items.length}
        empty={filter.status === 'DONE' ? 'Chưa có khoản hoàn tiền mặt nào được hoàn tất theo bộ lọc này.' : 'Không có khoản hoàn tiền mặt đang chờ chi trả.'}
      >
        {query.data?.items.map(task => (
          <RefundRow
            key={task.refundId + ':' + task.status}
            task={task}
            canOpenReservation={user.role !== 'manager'}
            onInspect={openLookupFor}
          />
        ))}
      </AdminRecordsTable>

      {query.data && query.data.total > 0 && (
        <Pager page={filter.page} size={query.data.pageSize} total={query.data.total} busy={query.isFetching} onPage={page => setFilter({ ...filter, page })} />
      )}
    </div>
  )
}

function RefundRow({ task, canOpenReservation, onInspect }: {
  task: CashRefundTask
  canOpenReservation: boolean
  onInspect: (code: string) => void
}) {
  return (
    <tr>
      <td>
        {canOpenReservation
          ? <Link to={'/dashboard/reservations?code=' + encodeURIComponent(task.code)}><b>{task.code}</b></Link>
          : <b>{task.code}</b>}
        <p>{task.guestName || 'Khách đặt phòng'}{task.guestPhone ? ' · ' + task.guestPhone : ''}</p>
        <small>
          <button type="button" className="btn" onClick={() => onInspect(task.code)}>Kiểm tra công nợ đơn</button>
        </small>
      </td>
      <td>
        <b>{task.branchName || ('Chi nhánh #' + task.branchId)}</b>
        <p><Badge value={task.reservationStatus || 'CANCELLED'} /></p>
      </td>
      <td>
        <b>{SOURCE_LABEL[task.source] ?? 'Hoàn tiền đặt phòng'}</b>
        {task.reason && <p className="op-note">{task.reason}</p>}
        <small>Phiếu hoàn #{task.refundId}{task.paymentId ? ` · Từ GD thu #${task.paymentId}` : ''}</small>
      </td>
      <td>
        <h3>{vnd(task.amount)}</h3>
      </td>
      <td>
        <span>Tạo: {fmtTime(task.requestedAt)}</span>
        {task.status === 'DONE' && (
          <>
            <p>Chi trả: {fmtTime(task.completedAt)}</p>
            {task.completedBy && <small>Người xác nhận: {task.completedBy}</small>}
          </>
        )}
      </td>
      <td>
        <Badge value={task.status || 'PENDING'} />
      </td>
      <td>
        {task.status === 'DONE'
          ? <span className="op-note">Đã hoàn tất chi trả</span>
          : <ConfirmCashForm reservationId={task.reservationId} refundId={task.refundId} code={task.code} amount={task.amount} />}
      </td>
    </tr>
  )
}

function ConfirmCashForm({ reservationId, refundId, code, amount }: {
  reservationId: number; refundId: number; code: string; amount: number
}) {
  const [returned, setReturned] = useState(false)
  const command = useCommand(() => Ops.confirmCashRefund(reservationId, refundId))
  return (
    <form className="op-form" style={{ marginTop: 0 }} onSubmit={e => {
      e.preventDefault()
      if (returned && !command.isPending && !command.isSuccess && confirm(`Xác nhận đã chi trả đủ ${vnd(amount)} tiền mặt cho khách (đơn ${code})?`)) {
        command.mutate(undefined)
      }
    }}>
      <label>
        <span>
          <input
            type="checkbox"
            checked={returned}
            disabled={command.isPending || command.isSuccess}
            onChange={e => setReturned(e.target.checked)}
          />{' '}
          Đã trả đủ {vnd(amount)} tiền mặt
        </span>
      </label>
      <button className="btn primary" disabled={!returned || command.isPending || command.isSuccess}>
        Xác nhận đã hoàn tiền
      </button>
      <Result command={command} message="Đã ghi nhận chi trả tiền mặt." />
    </form>
  )
}

function CheckoutRefundWorkbench({ code, canOpenReservation }: { code: string; canOpenReservation: boolean }) {
  const user = useActor()
  const query = useQuery({
    queryKey: ['operations', user.id, 'checkout-refund-context', code],
    queryFn: () => Ops.checkoutRefundContext(code),
  })
  const ctx = query.data

  return (
    <div className="op-page" style={{ marginTop: 8 }}>
      <State pending={query.isPending} error={query.error} retry={() => query.refetch()} />
      {ctx && (
        <div className="card op-form">
          <div className="op-actions" style={{ justifyContent: 'space-between' }}>
            <div>
              <Badge value={ctx.reservationStatus} />
              <h3 style={{ marginTop: 6 }}>{ctx.code} · {ctx.guestName}</h3>
              <p className="op-note">{ctx.branchName}{ctx.guestPhone ? ' · ' + ctx.guestPhone : ''}</p>
            </div>
            <div className="op-actions">
              <button type="button" className="btn" disabled={query.isFetching} onClick={() => query.refetch()}>Tải lại công nợ</button>
              {canOpenReservation && (
                <Link className="btn" to={'/dashboard/reservations?code=' + encodeURIComponent(ctx.code)}>Mở trang đơn</Link>
              )}
            </div>
          </div>

          <dl className="op-money">
            <div><dt>Tổng hóa đơn / đơn</dt><dd>{vnd(ctx.grossAmount)}</dd></div>
            <div><dt>Đã thu</dt><dd>{vnd(ctx.paidAmount)}</dd></div>
            <div><dt>Đã hoàn xong</dt><dd>{vnd(ctx.refundedAmount)}</dd></div>
            <div><dt>Đang chờ chi trả</dt><dd>{vnd(ctx.pendingRefundAmount)}</dd></div>
            {ctx.reservationStatus === 'CHECKED_IN' && (
              <div><dt>Cần lập phiếu hoàn dư</dt><dd>{vnd(ctx.unallocatedSurplus)}</dd></div>
            )}
          </dl>

          {ctx.reservationStatus === 'CHECKED_IN' && ctx.unallocatedSurplus > 0 && (
            <CreateCheckoutRefundForm key={ctx.reservationId + ':' + ctx.unallocatedSurplus + ':' + ctx.refunds.length} ctx={ctx} />
          )}

          {ctx.reservationStatus === 'CHECKED_IN' && ctx.unallocatedSurplus <= 0 && ctx.pendingRefundAmount <= 0 && (
            <p className="op-note">Đơn đang lưu trú hiện không có khoản tiền dư cần lập thêm phiếu hoàn.</p>
          )}

          {ctx.refunds.length > 0 && (
            <div>
              <h3>Các phiếu hoàn tiền của đơn ({ctx.refunds.length})</h3>
              <div className="admin-task-list" style={{ marginTop: 8 }}>
                {ctx.refunds.map(r => (
                  <div key={r.refundId + ':' + r.status} className="admin-record-row op-form">
                    <div className="op-actions" style={{ justifyContent: 'space-between' }}>
                      <div>
                        <b>Phiếu hoàn #{r.refundId} · {METHOD_LABEL[r.method] ?? r.method} · {vnd(r.amount)}</b>
                        <p className="op-note">
                          Từ GD thu #{r.paymentId}{r.reason ? ' · Lý do: ' + r.reason : ''} · Tạo lúc {fmtTime(r.requestedAt)}
                          {r.completedAt ? ` · Hoàn tất ${fmtTime(r.completedAt)}` : ''}
                          {r.completedBy ? ` (${r.completedBy})` : ''}
                        </p>
                      </div>
                      <Badge value={r.status} />
                    </div>
                    {r.status === 'PENDING' && r.method === 'CASH' && (
                      <ConfirmCashForm reservationId={ctx.reservationId} refundId={r.refundId} code={ctx.code} amount={r.amount} />
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  )
}

function CreateCheckoutRefundForm({ ctx }: { ctx: CheckoutRefundContext }) {
  const refundable = ctx.payments.filter(p => p.availableAmount > 0)
  const initialPayment = refundable.find(p => p.method === 'CASH') ?? refundable[0]
  const [paymentId, setPaymentId] = useState<number>(initialPayment?.paymentId ?? 0)
  const selected = refundable.find(p => p.paymentId === paymentId) ?? initialPayment
  const maxAllowed = selected ? Math.min(ctx.unallocatedSurplus, selected.availableAmount) : 0
  const [amount, setAmount] = useState<number>(maxAllowed)
  const [reason, setReason] = useState('Hoàn tiền chênh lệch khi trả phòng')
  const [idempotencyKey] = useState(() => 'checkout-refund:' + crypto.randomUUID())

  const command = useCommand(() => {
    if (!selected) throw new Error('Không tìm thấy giao dịch thu gốc còn hạn mức để hoàn tiền.')
    return Ops.requestCheckoutRefund(ctx.reservationId, {
      paymentId: selected.paymentId,
      amount,
      method: selected.method,
      idempotencyKey,
      reason: reason.trim(),
    })
  })

  if (!refundable.length) {
    return <p className="err" role="alert">Đơn có số dư cần hoàn nhưng không còn giao dịch PAID nào đủ hạn mức hoàn; cần kiểm tra đối soát.</p>
  }

  return (
    <form className="card op-form" onSubmit={e => {
      e.preventDefault()
      if (!command.isPending && !command.isSuccess && selected && amount > 0) command.mutate(undefined)
    }}>
      <h3>Lập phiếu hoàn tiền chênh lệch ({vnd(ctx.unallocatedSurplus)} chưa phân bổ)</h3>
      <p className="op-note">Phương thức hoàn tự động khớp với khoản thu gốc. Với tiền mặt, phiếu tạo ở trạng thái Chờ chi trả và chỉ hoàn tất sau khi xác nhận đã giao tiền cho khách.</p>
      <fieldset disabled={command.isPending || command.isSuccess}>
        <div className="op-grid">
          <label>
            Giao dịch thu gốc
            <SelectField value={String(selected?.paymentId ?? '')} onChange={e => {
              const nextId = Number(e.target.value)
              setPaymentId(nextId)
              const nextPayment = refundable.find(p => p.paymentId === nextId)
              if (nextPayment) setAmount(Math.min(ctx.unallocatedSurplus, nextPayment.availableAmount))
            }}>
              {refundable.map(p => (
                <option key={p.paymentId} value={p.paymentId}>
                  GD #{p.paymentId} · {METHOD_LABEL[p.method] ?? p.method} · Khả dụng {vnd(p.availableAmount)} / {vnd(p.amount)}
                </option>
              ))}
            </SelectField>
          </label>
          <label>
            Số tiền hoàn (tối đa {vnd(maxAllowed)})
            <input
              type="number"
              required
              min={0.01}
              max={maxAllowed}
              step="0.01"
              value={amount}
              onChange={e => setAmount(+e.target.value)}
            />
          </label>
        </div>
        <label>
          Lý do hoàn tiền
          <input required maxLength={500} value={reason} onChange={e => setReason(e.target.value)} />
        </label>
      </fieldset>
      <div className="op-actions">
        <button className="btn primary" disabled={command.isPending || command.isSuccess || !reason.trim() || amount <= 0 || amount > maxAllowed}>
          Tạo phiếu hoàn {selected?.method === 'CASH' ? 'tiền mặt (Chờ chi trả)' : (METHOD_LABEL[selected?.method ?? ''] ?? '')}
        </button>
      </div>
      <Result command={command} message={selected?.method === 'CASH' ? 'Đã tạo phiếu hoàn tiền mặt. Hãy tích xác nhận bên dưới sau khi trả tiền cho khách.' : 'Đã ghi nhận hoàn tiền.'} />
    </form>
  )
}
