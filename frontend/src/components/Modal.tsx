import { IconX } from '@tabler/icons-react'
import { useEffect, type ReactNode } from 'react'

export default function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])
  return (
    <div className="modal-backdrop-lite" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal-lite" role="dialog" aria-modal="true" aria-label={title}>
        <div className="d-flex align-items-center justify-content-between p-3 border-bottom">
          <h3 className="m-0 h4">{title}</h3>
          <button className="btn btn-icon btn-ghost-secondary" onClick={onClose} aria-label="Chiudi">
            <IconX size={18} />
          </button>
        </div>
        <div className="p-3">{children}</div>
      </div>
    </div>
  )
}
