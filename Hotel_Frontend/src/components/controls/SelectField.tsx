import { Children, Fragment, isValidElement, useCallback, useEffect, useId, useRef, useState } from 'react'
import type { CSSProperties, ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { useFieldPopover } from './useFieldPopover'

interface Option { value: string; label: string; disabled: boolean }
interface Props {
  children: ReactNode; value: string | number; onChange: (event: { target: { value: string } }) => void
  required?: boolean; disabled?: boolean; name?: string; id?: string
  style?: CSSProperties; className?: string; 'aria-label'?: string
}
function plain(node: ReactNode): string {
  return Children.toArray(node).map(child => isValidElement<{ children?: ReactNode }>(child) ? plain(child.props.children) : String(child)).join('')
}
function optionsFrom(children: ReactNode): Option[] {
  return Children.toArray(children).flatMap(child => {
    if (!isValidElement<{ children?: ReactNode; value?: string | number; disabled?: boolean }>(child)) return []
    if (child.type === Fragment) return optionsFrom(child.props.children)
    if (child.type !== 'option') return []
    return [{ value: String(child.props.value ?? plain(child.props.children)), label: plain(child.props.children), disabled: !!child.props.disabled }]
  })
}
export default function SelectField(props: Props) {
  const { value, children, onChange, disabled, required, name, id, style, className } = props
  const options = optionsFrom(children)
  const current = options.find(o => o.value === String(value))
  const [open, setOpen] = useState(false)
  const [search, setSearch] = useState('')
  const [active, setActive] = useState('')
  const close = useCallback(() => { setOpen(false); setSearch('') }, [])
  const { trigger, panel, position } = useFieldPopover(open, close, 260)
  const listId = useId()
  const list = useRef<HTMLDivElement>(null)
  const filter = useRef<HTMLInputElement>(null)
  const typeahead = useRef({ value: '', time: 0 })
  const normalize = (text: string) => text.normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd').toLowerCase()
  const shown = options.filter(o => normalize(o.label).includes(normalize(search)))
  const enabled = shown.filter(o => !o.disabled)
  const activeIndex = shown.findIndex(o => o.value === active)
  useEffect(() => {
    if (!open) return
    if (filter.current) filter.current.focus()
    else list.current?.focus()
  }, [open])
  useEffect(() => {
    if (open && activeIndex >= 0) document.getElementById(listId + '-' + activeIndex)?.scrollIntoView({ block: 'nearest' })
  }, [activeIndex, open, listId])
  function show() {
    if (disabled) return
    setActive((current && !current.disabled ? current : options.find(o => !o.disabled))?.value ?? '')
    setOpen(true)
  }
  function choose(option: Option) {
    if (option.disabled) return
    onChange({ target: { value: option.value } })
    close(); trigger.current?.focus()
  }
  return <span className={'su-field ' + (className ?? '')} style={style}>
    <button ref={trigger} id={id} type="button" className="su-field-trigger" role="combobox"
      disabled={disabled} aria-label={props['aria-label']} aria-expanded={open} aria-controls={open ? listId : undefined}
      aria-haspopup="listbox" aria-required={required}
      onClick={event => { event.preventDefault(); if (open) close(); else show() }}
      onKeyDown={event => { if (['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) { event.preventDefault(); show() } }}>
      <span className={String(value) === '' ? 'su-placeholder' : ''}>{current?.label ?? 'Chọn một lựa chọn'}</span>
      <svg viewBox="0 0 24 24" className={'su-chevron ' + (open ? 'is-open' : '')} fill="none" stroke="currentColor" strokeWidth="1.7" aria-hidden="true"><path d="m7 10 5 5 5-5" /></svg>
    </button>
    <select className="su-native" value={value} required={required} disabled={disabled} name={name}
      tabIndex={-1} aria-hidden="true" onChange={onChange}
      onInvalid={event => {
        event.preventDefault()
        if (event.currentTarget.form?.querySelector('input:invalid, select:invalid, textarea:invalid') === event.currentTarget) {
          show(); trigger.current?.focus()
        }
      }}>{children}</select>
    {open && !disabled && createPortal(<div ref={panel} className="su-popover su-select-panel" style={position}
      onKeyDown={event => {
        const index = enabled.findIndex(o => o.value === active)
        if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
          event.preventDefault()
          setActive(enabled[(index + (event.key === 'ArrowDown' ? 1 : -1) + enabled.length) % enabled.length]?.value ?? '')
        } else if ((event.key === 'Home' || event.key === 'End') && event.target === list.current) {
          event.preventDefault(); setActive((event.key === 'Home' ? enabled[0] : enabled.at(-1))?.value ?? '')
        } else if (event.key === 'Enter' || (event.key === ' ' && event.target === list.current)) {
          event.preventDefault(); const option = enabled.find(o => o.value === active); if (option) choose(option)
        } else if (event.key.length === 1 && event.target === list.current) {
          const now = event.timeStamp
          typeahead.current = { value: (now - typeahead.current.time < 650 ? typeahead.current.value : '') + event.key, time: now }
          const option = enabled.find(o => normalize(o.label).startsWith(normalize(typeahead.current.value)))
          if (option) setActive(option.value)
        }
      }}>
      {options.length > 7 && <div className="su-select-search">
        <input ref={filter} value={search} placeholder="Tìm lựa chọn..." aria-label="Tìm trong danh sách" role="combobox"
          aria-expanded="true" aria-controls={listId} aria-autocomplete="list"
          aria-activedescendant={activeIndex >= 0 ? listId + '-' + activeIndex : undefined}
          onChange={event => {
            setSearch(event.target.value)
            setActive(options.find(o => !o.disabled && normalize(o.label).includes(normalize(event.target.value)))?.value ?? '')
          }} />
      </div>}
      <div id={listId} ref={list} role="listbox" aria-label={props['aria-label'] ?? 'Các lựa chọn'} tabIndex={options.length > 7 ? -1 : 0}
        aria-activedescendant={activeIndex >= 0 ? listId + '-' + activeIndex : undefined} className="su-option-list">
        {shown.map((option, index) => <div key={option.value} id={listId + '-' + index} role="option"
          aria-selected={option.value === String(value)} aria-disabled={option.disabled}
          className={'su-option' + (option.value === String(value) ? ' is-selected' : '') + (option.value === active ? ' is-active' : '')}
          onPointerMove={() => { if (!option.disabled) setActive(option.value) }}
          onMouseDown={event => event.preventDefault()} onClick={() => choose(option)}>
          <span>{option.label}</span><span className="su-option-check" aria-hidden="true">{option.value === String(value) ? '✓' : ''}</span>
        </div>)}
        {!shown.length && <div className="su-no-options" role="status">Không tìm thấy lựa chọn phù hợp</div>}
      </div>
    </div>, document.body)}
  </span>
}
