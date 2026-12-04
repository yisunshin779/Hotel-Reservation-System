import { STATUS } from '../lib/operations'
import './OperationsUI.css'
export function State({ pending, error, retry }: { pending?: boolean; error?: Error | null; retry?: () => void }) {
  return <>{pending && <p role="status">Đang tải dữ liệu…</p>}{error && <div className="op-error" role="alert"><p>{error.message}</p>{retry && <button type="button" className="btn" onClick={retry}>Tải lại dữ liệu</button>}</div>}</>
}
export function Result({ command, message = 'Đã lưu thay đổi.' }: { command: { isPending: boolean; error: Error | null; isSuccess: boolean }; message?: string }) {
  return <><State error={command.error} />{command.isPending && <p role="status">Đang xử lý…</p>}{command.isSuccess && <p className="op-success" role="status">{message}</p>}</>
}
export function Pager({ page, size, total, busy, onPage }: { page: number; size: number; total: number; busy: boolean; onPage: (n: number) => void }) {
  return <nav className="op-actions" aria-label="Phân trang"><button type="button" className="btn" disabled={busy || page <= 1} onClick={() => onPage(page - 1)}>← Trước</button><span>Trang {page} · {total} kết quả</span><button type="button" className="btn" disabled={busy || page * size >= total} onClick={() => onPage(page + 1)}>Sau →</button></nav>
}
export function Badge({ value }: { value: string }) { return <span className="tag">{STATUS[value] ?? value}</span> }
