import { useCallback, useEffect, useId, useRef, useState } from 'react'
import type { KeyboardEvent } from 'react'
import { createPortal } from 'react-dom'
import { useTranslation } from 'react-i18next'
import { useFieldPopover } from './useFieldPopover'

interface Props {
  value: string; onChange: (event: { target: { value: string } }) => void
  min?: string; max?: string; required?: boolean; disabled?: boolean; name?: string; id?: string; 'aria-label'?: string
}
const iso = (date: Date) => [String(date.getFullYear()).padStart(4, '0'), String(date.getMonth() + 1).padStart(2, '0'), String(date.getDate()).padStart(2, '0')].join('-')
const parse = (value: string) => { const [year, month, day] = value.split('-').map(Number); return new Date(year, month - 1, day, 12) }
const monthStart = (date: Date) => new Date(date.getFullYear(), date.getMonth(), 1, 12)
export default function DateField(props: Props) {
  const { value, onChange, min, max, required, disabled, name, id } = props
  const { i18n } = useTranslation()
  const english = i18n.language.startsWith('en')
  const locale = english ? 'en-GB' : 'vi-VN'
  const [open, setOpen] = useState(false)
  const [month, setMonth] = useState(() => monthStart(value ? parse(value) : new Date()))
  const [focusDate, setFocusDate] = useState(value)
  const grid = useRef<HTMLDivElement>(null)
  const close = useCallback(() => setOpen(false), [])
  const { trigger, panel, position } = useFieldPopover(open, close, 320)
  const titleId = useId()
  const today = iso(new Date())
  const allowed = (date: string) => (!min || date >= min) && (!max || date <= max)
  const clamp = (date: string) => min && date < min ? min : max && date > max ? max : date
  const start = monthStart(month)
  start.setDate(1 - (start.getDay() + 6) % 7)
  const days = Array.from({ length: 42 }, (_, index) => {
    const date = new Date(start); date.setDate(start.getDate() + index); return date
  })
  useEffect(() => {
    if (open) grid.current?.querySelector<HTMLButtonElement>('[tabindex="0"]')?.focus()
  }, [open, focusDate])
  function show() {
    const next = clamp(value || today)
    setFocusDate(next); setMonth(monthStart(parse(next))); setOpen(true)
  }
  function choose(date: string) {
    onChange({ target: { value: date } }); close(); trigger.current?.focus()
  }
  function moveMonth(amount: number) {
    const target = new Date(month.getFullYear(), month.getMonth() + amount, 1, 12)
    const next = clamp(iso(target))
    setMonth(monthStart(parse(next))); setFocusDate(next)
  }
  function key(event: KeyboardEvent<HTMLButtonElement>, date: Date) {
    const next = new Date(date)
    if (event.key === 'ArrowLeft') next.setDate(next.getDate() - 1)
    else if (event.key === 'ArrowRight') next.setDate(next.getDate() + 1)
    else if (event.key === 'ArrowUp') next.setDate(next.getDate() - 7)
    else if (event.key === 'ArrowDown') next.setDate(next.getDate() + 7)
    else if (event.key === 'Home') next.setDate(next.getDate() - (next.getDay() + 6) % 7)
    else if (event.key === 'End') next.setDate(next.getDate() + 6 - (next.getDay() + 6) % 7)
    else if (event.key === 'PageUp' || event.key === 'PageDown') {
      event.preventDefault(); moveMonth(event.key === 'PageUp' ? -1 : 1); return
    } else return
    event.preventDefault()
    const target = clamp(iso(next)); setFocusDate(target); setMonth(monthStart(parse(target)))
  }
  const previousEnd = iso(new Date(month.getFullYear(), month.getMonth(), 0, 12))
  const nextStart = iso(new Date(month.getFullYear(), month.getMonth() + 1, 1, 12))
  return <span className="su-field">
    <button ref={trigger} type="button" id={id} className={'su-field-trigger su-date-trigger' + (!value ? ' is-empty' : '')}
      disabled={disabled} aria-label={props['aria-label']} aria-haspopup="dialog" aria-expanded={open}
      aria-controls={open ? titleId + '-dialog' : undefined}
      onClick={event => { event.preventDefault(); if (open) close(); else show() }}
      onKeyDown={event => { if (event.key === 'ArrowDown') { event.preventDefault(); show() } }}>
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true"><rect x="3" y="5" width="18" height="16" rx="3" /><path d="M7 3v4m10-4v4M3 11h18m-12 4h3" /></svg>
      <span>{value ? parse(value).toLocaleDateString(locale, { day: '2-digit', month: '2-digit', year: 'numeric' }) : english ? 'Choose a date' : 'Chọn ngày'}</span>
    </button>
    <input className="su-native" type="date" value={value} min={min} max={max} name={name}
      required={required} disabled={disabled} tabIndex={-1} aria-hidden="true" onChange={onChange}
      onInvalid={event => {
        event.preventDefault()
        if (event.currentTarget.form?.querySelector('input:invalid, select:invalid, textarea:invalid') === event.currentTarget) show()
      }} />
    {open && !disabled && createPortal(<div ref={panel} id={titleId + '-dialog'} className="su-popover su-calendar"
      role="dialog" aria-modal="false" aria-labelledby={titleId} style={position}>
      <div className="su-calendar-eyebrow">{english ? 'PLAN YOUR STAY' : 'LÊN LỊCH CHUYẾN ĐI'}</div>
      <div className="su-calendar-header">
        <h3 id={titleId} aria-live="polite">{month.toLocaleDateString(locale, { month: 'long', year: 'numeric' })}</h3>
        <div className="su-calendar-nav">
          <button type="button" aria-label={english ? 'Previous month' : 'Tháng trước'} disabled={!!min && previousEnd < min} onClick={() => moveMonth(-1)}>‹</button>
          <button type="button" aria-label={english ? 'Next month' : 'Tháng sau'} disabled={!!max && nextStart > max} onClick={() => moveMonth(1)}>›</button>
        </div>
      </div>
      <div className="su-weekdays" aria-hidden="true">{(english ? ['Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa', 'Su'] : ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN']).map(day => <span key={day}>{day}</span>)}</div>
      <div ref={grid} className="su-calendar-grid" role="grid" aria-label={english ? 'Choose a date' : 'Chọn ngày'}>
        {Array.from({ length: 6 }, (_, row) => <div role="row" key={row}>{days.slice(row * 7, row * 7 + 7).map(date => {
          const day = iso(date)
          return <div role="gridcell" aria-selected={day === value} key={day}><button type="button"
            disabled={!allowed(day)} tabIndex={day === focusDate ? 0 : -1}
            className={'su-day' + (date.getMonth() !== month.getMonth() ? ' is-outside' : '') + (day === value ? ' is-selected' : '') + (day === today ? ' is-today' : '')}
            aria-label={date.toLocaleDateString(locale, { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' })}
            aria-current={day === today ? 'date' : undefined}
            onKeyDown={event => key(event, date)} onClick={() => choose(day)}>{date.getDate()}</button></div>
        })}</div>)}
      </div>
      <div className="su-calendar-footer">
        <button type="button" disabled={!allowed(today)} onClick={() => choose(today)}>{english ? 'Today' : 'Hôm nay'}</button>
        {!required && value ? <button type="button" onClick={() => choose('')}>{english ? 'Clear' : 'Xóa ngày'}</button>
          : <span>{english ? 'Day / Month / Year' : 'Ngày / Tháng / Năm'}</span>}
      </div>
    </div>, document.body)}
  </span>
}
