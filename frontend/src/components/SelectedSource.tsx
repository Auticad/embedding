import { useEffect, useRef, type ReactNode } from 'react'
import type { ChunkView } from '../types'

/**
 * Fonte selezionata sulla mappa, sotto la mappa a tutta larghezza: il testo del chunk si legge per intero
 * (con scorrimento interno solo se molto lungo). Quando cambia la selezione la pagina scorre il minimo
 * necessario per mostrarla; i figli sono i punti collegati, se ci sono.
 */
export default function SelectedSource({ chunk, filename, children }: { chunk: ChunkView; filename: string; children?: ReactNode }) {
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    ref.current?.scrollIntoView({ behavior: 'smooth', block: 'nearest' })
  }, [chunk])
  return (
    <div className="card mt-3 source-panel" ref={ref}>
      <div className="card-header">
        <h3 className="card-title">Fonte selezionata</h3>
        <span className="ms-auto text-secondary small">chunk #{chunk.chunkIndex + 1}</span>
      </div>
      <div className="card-body">
        <div className="fw-bold">{filename}</div>
        <div className="text-secondary small mb-2">
          {chunk.section ? `${chunk.section}` : ''}{chunk.section && chunk.page != null ? ' · ' : ''}{chunk.page != null ? `pagina ${chunk.page}` : ''}
        </div>
        <div className="source-text">{chunk.content}</div>
        {children}
      </div>
    </div>
  )
}
