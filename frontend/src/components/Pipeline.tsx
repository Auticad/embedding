import { IconCheck, IconCircleDashed, IconLoader2, IconX } from '@tabler/icons-react'
import { useEffect, useReducer, useRef } from 'react'
import { sse } from '../api'

export interface PipelineState {
  phase: 'PARSING' | 'CHUNKING' | 'EMBEDDING' | 'STORING' | 'DONE' | 'ERROR' | 'WAIT'
  sections: number
  pages: number
  chunks: { index: number; tokens: number; section: string; page: number; text: string }[]
  totalChunks: number
  totalTokens: number
  batches: { from: number; to: number; ms: number; vectors: { index: number; norm: number; head: number[] }[] }[]
  embeddedCount: number
  durationMs: number
  warning: string
  error: string | null
}

const initial: PipelineState = {
  phase: 'WAIT', sections: 0, pages: 0, chunks: [], totalChunks: 0, totalTokens: 0, batches: [], embeddedCount: 0,
  durationMs: 0, warning: '', error: null,
}

type Action = { type: string; data: Record<string, unknown> } | { type: '__reset' }

function reducer(s: PipelineState, a: Action): PipelineState {
  if (a.type === '__reset') return initial
  const d = (a as { data: Record<string, unknown> }).data
  switch (a.type) {
    case 'phase':
      return { ...s, phase: d.phase as PipelineState['phase'] }
    case 'parsed':
      return { ...s, sections: d.sections as number, pages: d.pages as number }
    case 'chunk':
      return {
        ...s,
        totalChunks: d.total as number,
        chunks: [...s.chunks, { index: d.index as number, tokens: d.tokens as number, section: d.section as string, page: d.page as number, text: d.text as string }],
      }
    case 'chunked':
      return { ...s, totalChunks: d.chunks as number, totalTokens: d.tokens as number }
    case 'embedded': {
      const batch = { from: d.from as number, to: d.to as number, ms: d.ms as number, vectors: d.vectors as PipelineState['batches'][number]['vectors'] }
      return { ...s, batches: [...s.batches, batch], embeddedCount: (d.to as number) + 1 }
    }
    case 'done':
      return { ...s, phase: 'DONE', durationMs: d.durationMs as number, warning: (d.warning as string) || '' }
    case 'error':
      return { ...s, phase: 'ERROR', error: d.message as string }
    default:
      return s
  }
}

const STEPS: { key: PipelineState['phase']; label: string }[] = [
  { key: 'PARSING', label: 'Lettura' },
  { key: 'CHUNKING', label: 'Chunking' },
  { key: 'EMBEDDING', label: 'Embedding' },
  { key: 'STORING', label: 'Salvataggio' },
]

function stepStatus(state: PipelineState, key: PipelineState['phase']): 'done' | 'active' | 'wait' {
  const order = ['WAIT', 'PARSING', 'CHUNKING', 'EMBEDDING', 'STORING', 'DONE']
  if (state.phase === 'ERROR') return 'wait'
  const cur = order.indexOf(state.phase)
  const me = order.indexOf(key)
  if (cur > me) return 'done'
  return cur === me ? 'active' : 'wait'
}

/** Segue in tempo reale l'elaborazione di un documento (SSE) e mostra chunk ed embedding man mano che nascono. */
export default function Pipeline({ documentId, onFinished }: { documentId: string; onFinished: () => void }) {
  const [state, dispatch] = useReducer(reducer, initial)
  const finished = useRef(onFinished)
  finished.current = onFinished

  useEffect(() => {
    const ctrl = new AbortController()
    dispatch({ type: '__reset' })
    ;(async () => {
      try {
        for await (const ev of sse(`/api/documents/${documentId}/events`, { signal: ctrl.signal })) {
          const payload = JSON.parse(ev.data) as { type?: string; data?: Record<string, unknown> }
          if (ev.event === 'idle') break
          dispatch({ type: ev.event, data: payload.data ?? {} })
          if (ev.event === 'done' || ev.event === 'error') break
        }
      } catch (e) {
        if ((e as Error).name !== 'AbortError') dispatch({ type: 'error', data: { message: (e as Error).message } })
      } finally {
        finished.current()
      }
    })()
    return () => ctrl.abort()
  }, [documentId])

  const chunkPct = state.totalChunks ? Math.round((state.chunks.length / state.totalChunks) * 100) : 0
  const embPct = state.totalChunks ? Math.round((state.embeddedCount / state.totalChunks) * 100) : 0

  return (
    <div>
      <div className="d-flex gap-4 mb-3 flex-wrap">
        {STEPS.map((s) => {
          const st = stepStatus(state, s.key)
          return (
            <div key={s.key} className={`d-flex align-items-center gap-1 step-${st}`}>
              {st === 'done' ? <IconCheck size={18} /> : st === 'active' ? <IconLoader2 size={18} className="spin" /> : <IconCircleDashed size={18} />}
              <strong>{s.label}</strong>
            </div>
          )
        })}
        {state.phase === 'DONE' && <span className="badge bg-green-lt">Completato in {(state.durationMs / 1000).toFixed(1)} s</span>}
        {state.phase === 'ERROR' && <span className="badge bg-red-lt"><IconX size={14} /> Errore</span>}
      </div>

      {state.error && <div className="alert alert-danger">{state.error}</div>}
      {state.warning && <div className="alert alert-warning">{state.warning}</div>}

      <div className="row g-3">
        <div className="col-md-6">
          <div className="d-flex justify-content-between small mb-1">
            <span>Chunk prodotti{state.sections ? ` (${state.sections} sezioni${state.pages ? `, ${state.pages} pagine` : ''})` : ''}</span>
            <span>{state.chunks.length}/{state.totalChunks || '?'} · {state.totalTokens} token</span>
          </div>
          <div className="progress mb-2"><div className="progress-bar" style={{ width: `${chunkPct}%` }} /></div>
          <div className="scroll-box border rounded">
            {state.chunks.map((c) => (
              <div key={c.index} className="p-2 border-bottom">
                <div className="d-flex justify-content-between">
                  <span className="fw-bold small">#{c.index + 1}{c.section ? ` · ${c.section}` : ''}</span>
                  <span className="badge bg-azure-lt">{c.tokens} tk{c.page ? ` · p.${c.page}` : ''}</span>
                </div>
                <div className="text-secondary small">{c.text}</div>
              </div>
            ))}
            {!state.chunks.length && <div className="p-3 text-secondary small">In attesa dei primi chunk...</div>}
          </div>
        </div>
        <div className="col-md-6">
          <div className="d-flex justify-content-between small mb-1">
            <span>Embeddings (1536 dimensioni)</span>
            <span>{state.embeddedCount}/{state.totalChunks || '?'}</span>
          </div>
          <div className="progress mb-2"><div className="progress-bar bg-green" style={{ width: `${embPct}%` }} /></div>
          <div className="scroll-box border rounded">
            {state.batches.flatMap((b) =>
              b.vectors.map((v) => (
                <div key={v.index} className="p-2 border-bottom mono">
                  <span className="text-secondary">#{v.index + 1}</span> norma {v.norm} · [{v.head.map((x) => x.toFixed(3)).join(', ')}, ...]
                </div>
              )),
            )}
            {!state.batches.length && <div className="p-3 text-secondary small">Gli embeddings compaiono a lotti.</div>}
          </div>
          {state.batches.length > 0 && (
            <div className="text-secondary small mt-1">
              Lotti: {state.batches.length} · ultimo lotto {state.batches[state.batches.length - 1].ms} ms
            </div>
          )}
        </div>
      </div>
    </div>
  )
}
