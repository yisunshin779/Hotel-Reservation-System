import type { ReactNode } from 'react'
export default function AdminRecordsTable({ label, headings, count, empty = 'Chưa có dữ liệu.', children }: {
  label: string; headings: string[]; count?: number; empty?: string; children: ReactNode
}) {
  return <section className="admin-records-section">
    <div className="admin-records-heading"><h2>{label}</h2>{count != null && <span>{count} mục</span>}</div>
    {count === 0 ? <p className="admin-records-empty">{empty}</p> : <div className="admin-record-table"><table aria-label={label}>
      <thead><tr>{headings.map(heading => <th key={heading}>{heading}</th>)}</tr></thead><tbody>{children}</tbody>
    </table></div>}
  </section>
}
