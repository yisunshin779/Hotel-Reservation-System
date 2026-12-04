import { useEffect, useLayoutEffect, useRef, useState } from 'react'

export function useFieldPopover(open: boolean, close: () => void, width: number) {
  const trigger = useRef<HTMLButtonElement>(null)
  const panel = useRef<HTMLDivElement>(null)
  const [position, setPosition] = useState({ top: 0, left: 0, width })
  useLayoutEffect(() => {
    if (!open || !trigger.current) return
    const place = () => {
      const rect = trigger.current!.getBoundingClientRect()
      const panelWidth = Math.min(Math.max(width, rect.width), window.innerWidth - 24)
      const height = panel.current?.offsetHeight ?? 360
      const below = window.innerHeight - rect.bottom - 12
      const top = below >= height || rect.top < height + 12
        ? Math.min(rect.bottom + 8, Math.max(12, window.innerHeight - height - 12))
        : rect.top - height - 8
      setPosition({ top: Math.max(12, top), left: Math.max(12, Math.min(rect.left, window.innerWidth - panelWidth - 12)), width: panelWidth })
    }
    place()
    const observer = new ResizeObserver(place)
    if (panel.current) observer.observe(panel.current)
    window.addEventListener('resize', place)
    // Capture also catches scroll in tables/dialogs; the panel itself can scroll freely.
    const scroll = (event: Event) => { if (!panel.current?.contains(event.target as Node)) place() }
    window.addEventListener('scroll', scroll, true)
    return () => { observer.disconnect(); window.removeEventListener('resize', place); window.removeEventListener('scroll', scroll, true) }
  }, [open, width])
  useEffect(() => {
    if (!open) return
    const outside = (event: Event) => {
      const target = event.target as Node
      if (!trigger.current?.contains(target) && !panel.current?.contains(target)) close()
    }
    const escape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); close(); trigger.current?.focus() }
    }
    document.addEventListener('pointerdown', outside)
    document.addEventListener('focusin', outside)
    document.addEventListener('keydown', escape, true)
    return () => {
      document.removeEventListener('pointerdown', outside)
      document.removeEventListener('focusin', outside)
      document.removeEventListener('keydown', escape, true)
    }
  }, [open, close])
  return { trigger, panel, position }
}
