import { IconEye, IconTrash, IconUpload } from '@tabler/icons-react'
import { useCallback, useEffect, useRef, useState, type DragEvent } from 'react'
import { api, formatBytes } from '../api'
import Modal from '../components/Modal'
import Pipeline from '../components/Pipeline'
import type { ChunkView, DocSummary, StagePreview } from '../types'

const STATUS: Record<DocSummary['status'], { label: string; cls: string }> = {
  STAGED: { label: 'In anteprima', cls: 'bg-yellow-lt' },
  PROCESSING: { label: 'In elaborazione', cls: 'bg-blue-lt' },
  READY: { label: 'Pronto', cls: 'bg-green-lt' },
  FAILED: { label: 'Errore', cls: 'bg-red-lt' },
}

export default function DocumentsPage() {
  const [docs, setDocs] = useState<DocSummary[]>([])
  const [preview, setPreview] = useState<StagePreview | null>(null)
  const [processingId, setProcessingId] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [over, setOver] = useState(false)
  const [viewing, setViewing] = useState<DocSummary | null>(null)
  const fileInput = useRef<HTMLInputElement>(null)

  const load = useCallback(async (resume = false) => {
    try {
      const list = await api<DocSummary[]>('/api/documents')
      setDocs(list)
      // solo al primo caricamento della pagina: riprende l'elaborazione ancora in corso (es. dopo un refresh)
      if (resume) {
        const p = list.find((d) => d.status === 'PROCESSING')
        if (p) setProcessingId(p.id)
      }
    } catch (e) {
      setError((e as Error).message)
    }
  }, [])

  useEffect(() => {
    void load(true)
  }, [load])

  async function stage(file: File) {
    setError(null)
    setBusy(true)
    try {
      const form = new FormData()
      form.append('file', file)
      setPreview(await api<StagePreview>('/api/documents/stage', { form }))
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
      if (fileInput.current) fileInput.current.value = ''
    }
  }

  async function confirm() {
    if (!preview) return
    setBusy(true)
    setError(null)
    try {
      await api(`/api/documents/${preview.id}/confirm`, { method: 'POST', body: {} })
      setProcessingId(preview.id)
      setPreview(null)
      void load()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  async function cancelPreview() {
    if (!preview) return
    const id = preview.id
    setPreview(null)
    await api(`/api/documents/${id}`, { method: 'DELETE' }).catch(() => undefined)
    void load()
  }

  async function remove(d: DocSummary) {
    if (!window.confirm(`Eliminare "${d.filename}" e i suoi ${d.chunkCount} chunk?`)) return
    try {
      await api(`/api/documents/${d.id}`, { method: 'DELETE' })
      if (processingId === d.id) setProcessingId(null)
      void load()
    } catch (e) {
      setError((e as Error).message)
    }
  }

  function onDrop(e: DragEvent) {
    e.preventDefault()
    setOver(false)
    const f = e.dataTransfer.files[0]
    if (f) void stage(f)
  }

  return (
    <>
      <div className="page-header mb-3">
        <h2 className="page-title">Documenti</h2>
        <div className="text-secondary">Carica PDF, HTML o DOCX: vedi l'anteprima, conferma e segui in diretta chunking ed embedding.</div>
      </div>
      {error && <div className="alert alert-danger" role="alert">{error}</div>}

      {!preview && !processingId && (
        <div className="card mb-3">
          <div className="card-body">
            <div
              className={`drop-zone ${over ? 'over' : ''}`}
              onClick={() => fileInput.current?.click()}
              onDragOver={(e) => { e.preventDefault(); setOver(true) }}
              onDragLeave={() => setOver(false)}
              onDrop={onDrop}
            >
              <IconUpload size={36} className="text-secondary mb-2" />
              <div className="fw-bold">{busy ? 'Analisi del file...' : 'Trascina qui un file oppure clicca per sceglierlo'}</div>
              <div className="text-secondary small">PDF, HTML, DOCX · massimo 25 MB · il file non viene elaborato finche' non confermi</div>
              <input ref={fileInput} type="file" hidden accept=".pdf,.html,.htm,.docx" onChange={(e) => e.target.files?.[0] && void stage(e.target.files[0])} />
            </div>
          </div>
        </div>
      )}

      {preview && (
        <div className="card mb-3">
          <div className="card-header">
            <h3 className="card-title">Anteprima: {preview.filename}</h3>
          </div>
          <div className="card-body">
            <div className="row g-3 mb-3">
              {[
                ['Tipo', preview.type],
                ['Dimensione', formatBytes(preview.sizeBytes)],
                ['Pagine', preview.pageCount ?? 'n/d'],
                ['Sezioni', preview.sections],
                ['Chunk stimati', preview.estimatedChunks],
                ['Token stimati', preview.estimatedTokens.toLocaleString('it-IT')],
              ].map(([k, v]) => (
                <div className="col-6 col-md-2" key={String(k)}>
                  <div className="text-secondary small">{k}</div>
                  <div className="fw-bold">{v}</div>
                </div>
              ))}
            </div>
            <div className="alert alert-info py-2">
              Costo stimato dell'embedding con <strong>{preview.embeddingModel}</strong>: circa <strong>${preview.estimatedCostUsd.toFixed(5)}</strong>.
              Verra' eseguita una sola elaborazione per questo caricamento.
            </div>
            <div className="row g-3">
              <div className="col-md-4">
                <div className="fw-bold mb-1">Struttura</div>
                <div className="scroll-box border rounded p-2">
                  {preview.outline.length ? preview.outline.map((o, i) => <div key={i} className="small">• {o}</div>) : <span className="text-secondary small">Nessun titolo rilevato</span>}
                </div>
              </div>
              <div className="col-md-8">
                <div className="fw-bold mb-1">Primi chunk</div>
                <div className="scroll-box border rounded">
                  {preview.firstChunks.map((c) => (
                    <div key={c.index} className="p-2 border-bottom">
                      <div className="d-flex justify-content-between small">
                        <strong>#{c.index + 1}{c.section ? ` · ${c.section}` : ''}</strong>
                        <span className="badge bg-azure-lt">{c.tokens} tk</span>
                      </div>
                      <div className="text-secondary small">{c.text}</div>
                    </div>
                  ))}
                </div>
              </div>
            </div>
          </div>
          <div className="card-footer text-end">
            <button className="btn btn-link link-secondary me-2" onClick={() => void cancelPreview()} disabled={busy}>Annulla</button>
            <button className="btn btn-primary" onClick={() => void confirm()} disabled={busy}>Conferma ed elabora</button>
          </div>
        </div>
      )}

      {processingId && (
        <div className="card mb-3">
          <div className="card-header">
            <h3 className="card-title">Elaborazione in diretta</h3>
          </div>
          <div className="card-body">
            <Pipeline documentId={processingId} onFinished={() => void load()} />
          </div>
          <div className="card-footer text-end">
            <button className="btn btn-outline-primary btn-sm" onClick={() => setProcessingId(null)}>Chiudi e carica un altro file</button>
          </div>
        </div>
      )}

      <div className="card">
        <div className="card-header">
          <h3 className="card-title">I tuoi documenti ({docs.filter((d) => d.status !== 'STAGED').length})</h3>
        </div>
        <div className="table-responsive">
          <table className="table card-table table-vcenter">
            <thead>
              <tr><th>Nome</th><th>Tipo</th><th>Dimensione</th><th>Stato</th><th className="text-end">Chunk</th><th className="text-end">Token</th><th>Caricato</th><th /></tr>
            </thead>
            <tbody>
              {docs.filter((d) => d.status !== 'STAGED').map((d) => (
                <tr key={d.id}>
                  <td>
                    <div className="fw-bold">{d.filename}</div>
                    {d.error && <div className="text-danger small">{d.error}</div>}
                  </td>
                  <td><span className="badge bg-secondary-lt">{d.type}</span></td>
                  <td>{formatBytes(d.sizeBytes)}{d.pageCount ? ` · ${d.pageCount} p.` : ''}</td>
                  <td><span className={`badge ${STATUS[d.status].cls}`}>{STATUS[d.status].label}</span></td>
                  <td className="text-end">{d.chunkCount}</td>
                  <td className="text-end">{d.tokenCount.toLocaleString('it-IT')}</td>
                  <td className="text-secondary small">{new Date(d.createdAt).toLocaleString('it-IT')}</td>
                  <td className="text-end text-nowrap">
                    <button className="btn btn-icon btn-ghost-primary" title="Vedi i chunk" disabled={d.status !== 'READY'} onClick={() => setViewing(d)}><IconEye size={18} /></button>
                    <button className="btn btn-icon btn-ghost-danger" title="Elimina" onClick={() => void remove(d)}><IconTrash size={18} /></button>
                  </td>
                </tr>
              ))}
              {!docs.some((d) => d.status !== 'STAGED') && (
                <tr><td colSpan={8} className="text-center text-secondary py-4">Nessun documento: carica il primo qui sopra.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      </div>

      {viewing && <ChunksModal doc={viewing} onClose={() => setViewing(null)} />}
    </>
  )
}

function ChunksModal({ doc, onClose }: { doc: DocSummary; onClose: () => void }) {
  const [chunks, setChunks] = useState<ChunkView[] | null>(null)
  useEffect(() => {
    api<ChunkView[]>(`/api/documents/${doc.id}/chunks?limit=200`).then(setChunks).catch(() => setChunks([]))
  }, [doc.id])
  return (
    <Modal title={doc.filename} onClose={onClose}>
      {!chunks && <div className="spinner-border spinner-border-sm" />}
      <div style={{ maxHeight: '65vh', overflow: 'auto' }}>
        {chunks?.map((c) => (
          <div key={c.id} className="border rounded p-2 mb-2">
            <div className="d-flex justify-content-between small mb-1">
              <strong>#{c.chunkIndex + 1}{c.section ? ` · ${c.section}` : ''}{c.page != null ? ` · p.${c.page}` : ''}</strong>
              <span className="badge bg-azure-lt">{c.tokens} tk</span>
            </div>
            <div className="small answer-text">{c.content}</div>
          </div>
        ))}
      </div>
    </Modal>
  )
}
