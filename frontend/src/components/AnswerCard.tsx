import { IconBook2, IconTool, IconWorld } from '@tabler/icons-react'
import Markdown from './Markdown'
import type { Card, Source } from '../types'

const TOOL_LABELS: Record<string, string> = {
  searchDocuments: 'Ricerca nei documenti',
  listDocuments: 'Elenco documenti',
  getDocumentOutline: 'Struttura documento',
  compareDocuments: 'Confronto documenti',
}

/** Risposta del chatbot come card: titolo, testo con citazioni cliccabili, fonti interne ed esterne. */
export default function AnswerCard({ card, onOpen }: { card: Card; onOpen: (s: Source) => void }) {
  return (
    <div className="card">
      <div className="card-header">
        <h3 className="card-title">{card.title}</h3>
        {!card.grounded && <span className="badge bg-yellow-lt ms-auto">Senza citazioni</span>}
      </div>
      <div className="card-body">
        <Markdown text={card.answer} sources={card.internalSources} onOpen={onOpen} />
      </div>
      <div className="card-body border-top">
        <div className="fw-bold mb-2"><IconBook2 size={16} className="me-1" />Fonti interne</div>
        {card.internalSources.length === 0 && <div className="text-secondary small">Nessun passaggio dei tuoi documenti usato.</div>}
        <div className="list-group list-group-flush">
          {card.internalSources.map((s) => (
            <button key={s.chunkId} className="list-group-item list-group-item-action px-0 text-start" onClick={() => onOpen(s)}>
              <div className="d-flex justify-content-between">
                <span><span className="cite">{s.n}</span> <strong>{s.filename}</strong>{s.section ? ` · ${s.section}` : ''}{s.page != null ? ` · p.${s.page}` : ''}</span>
                <span className="badge bg-azure-lt" title="Similarita' coseno con la domanda">{s.score.toFixed(2)}</span>
              </div>
              <div className="text-secondary small mt-1">{s.snippet}</div>
            </button>
          ))}
        </div>
      </div>
      <div className="card-body border-top">
        <div className="fw-bold mb-1"><IconWorld size={16} className="me-1" />Fonti esterne</div>
        <div className="text-secondary small">
          {card.externalSources.length === 0 ? "Nessuna: l'app risponde solo con i tuoi documenti e non consulta il web." : `${card.externalSources.length} fonti`}
        </div>
      </div>
      {card.tools.length > 0 && (
        <div className="card-footer">
          <IconTool size={16} className="me-1 text-secondary" />
          <span className="text-secondary small me-2">Strumenti usati:</span>
          {card.tools.map((t) => <span key={t} className="badge bg-secondary-lt me-1">{TOOL_LABELS[t] ?? t}</span>)}
        </div>
      )}
    </div>
  )
}
