import SelectField from './SelectField'

interface Props {
  value: string; onChange: (event: { target: { value: string } }) => void
  required?: boolean; disabled?: boolean
}
export default function TimeField({ value, onChange, required, disabled }: Props) {
  const [hour = '', minute = ''] = value.split(':')
  return <span className="su-time-field">
    <SelectField aria-label="Giờ" value={hour} required={required} disabled={disabled}
      onChange={event => onChange({ target: { value: event.target.value + ':' + (minute || '00') } })}>
      <option value="" disabled>Giờ</option>{Array.from({ length: 24 }, (_, n) => {
        const text = String(n).padStart(2, '0'); return <option key={text} value={text}>{text} giờ</option>
      })}
    </SelectField>
    <span className="su-time-separator" aria-hidden="true">:</span>
    <SelectField aria-label="Phút" value={minute} required={required} disabled={disabled}
      onChange={event => onChange({ target: { value: (hour || '00') + ':' + event.target.value } })}>
      <option value="" disabled>Phút</option>{Array.from({ length: 60 }, (_, n) => {
        const text = String(n).padStart(2, '0'); return <option key={text} value={text}>{text} phút</option>
      })}
    </SelectField>
  </span>
}
