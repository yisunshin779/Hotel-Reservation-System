import { useQuery } from '@tanstack/react-query'
import { Ops } from '../api/operations'
import { RoleRequestsApi } from '../api/hotel'
import { State } from './OperationsUI'
import { useActor } from '../lib/operations'
import SelectField from './controls/SelectField'

export default function BranchPicker({ value, onChange, disabled = false }: { value: string; onChange: (id: string) => void; disabled?: boolean }) {
  const user = useActor()
  const query = useQuery({ queryKey: ['operations', user.id, 'branch-options'], queryFn: async () => user.role === 'admin' ? Ops.branches() : RoleRequestsApi.branches() })
  const branches = user.role === 'admin' ? query.data : query.data?.filter(b => String(b.id) === user.branchId)
  return <div><label>Chi nhánh<SelectField value={value} disabled={disabled || query.isPending || user.role !== 'admin'} onChange={e => onChange(e.target.value)}>
    <option value="">Chọn chi nhánh</option>{branches?.map(b => <option key={b.id} value={b.id}>{b.name}</option>)}
    {value && branches && !branches.some(b => String(b.id) === value) && <option value={value}>Chi nhánh của bạn</option>}
  </SelectField></label><State error={query.error} retry={() => query.refetch()} /></div>
}
