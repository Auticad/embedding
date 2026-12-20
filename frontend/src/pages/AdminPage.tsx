import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from '../api'
import type { BenchEngine, BenchJob, EvalReport, SystemInfo, VectorStatus } from '../types'

const ms = (v: number, d = 2) => v.toLocaleString('it-IT', { minimumFractionDigits: d, maximumFractionDigits: d })

export default function AdminPage() {
  const [status, setStatus] = useState<VectorStatus | null>(null)
  const [info, setInfo] = useState<SystemInfo | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [message, setMessage] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const load = useCallback(async () => {
    try {
      const [s, i] = await Promise.all([api<VectorStatus>('/api/admin/vector/status'), api<SystemInfo>('/api/system/info')])
      setStatus(s)
      setInfo(i)
    } catch (e) {
      setError((e as Error).message)
    }
  }, [])

  useEffect(() => { void load() }, [load])

  async function run(fn: () => Promise<unknown>, ok: string) {
    setBusy(true)
    setError(null)
    setMessage(null)
    try {
      await fn()
      setMessage(ok)
      await load()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const setActive = (active: string) => run(() => api('/api/admin/vector', { method: 'PUT', body: { active } }), `Indice attivo: ${active}`)
  const setDual = (dualWrite: boolean) => run(() => api('/api/admin/vector', { method: 'PUT', body: { dualWrite } }), dualWrite ? 'Doppia scrittura attiva' : 'Doppia scrittura disattivata')
  const reindex = () => run(() => api('/api/admin/vector/reindex-qdrant', { method: 'POST', body: {} }), 'Qdrant ricostruito da pgvector')

  return (
    <>
      <div className="page-header mb-3">
        <h2 className="page-title">Amministrazione</h2>
        <div className="text-secondary">pgvector e' la fonte di verita'. Qdrant e' un indice secondario selezionabile, usato per imparare e confrontare.</div>
      </div>
      {error && <div className="alert alert-danger">{error}</div>}
      {message && <div className="alert alert-success">{message}</div>}

      <div className="row g-3 mb-3">
        <div className="col-lg-6">
          <div className="card h-100">
            <div className="card-header"><h3 className="card-title">Indice vettoriale</h3></div>
            <div className="card-body">
              {status && (
                <>
                  <div className="row mb-3">
                    <div className="col-6"><div className="text-secondary small">pgvector</div><div className="h3 m-0">{status.pgvectorCount.toLocaleString('it-IT')} chunk</div></div>
                    <div className="col-6">
                      <div className="text-secondary small">Qdrant {status.qdrantAvailable ? <span className="badge bg-green-lt">raggiungibile</span> : <span className="badge bg-red-lt">non raggiungibile</span>}</div>
                      <div className="h3 m-0">{status.qdrantCount == null ? 'n/d' : `${status.qdrantCount.toLocaleString('it-IT')} chunk`}</div>
                    </div>
                  </div>
                  {status.fallback && <div className="alert alert-warning py-2">Qdrant richiesto ma non raggiungibile: le ricerche usano pgvector.</div>}
                  <div className="mb-3">
                    <div className="form-label">Indice usato dalle ricerche</div>
                    <div className="btn-group">
                      <button className={`btn ${status.effective === 'pgvector' ? 'btn-primary' : 'btn-outline-primary'}`} disabled={busy} onClick={() => void setActive('pgvector')}>pgvector</button>
                      <button className={`btn ${status.effective === 'qdrant' ? 'btn-primary' : 'btn-outline-primary'}`} disabled={busy || !status.qdrantAvailable} onClick={() => void setActive('qdrant')}>Qdrant</button>
                    </div>
                  </div>
                  <label className="form-check form-switch">
                    <input className="form-check-input" type="checkbox" checked={status.dualWrite} disabled={busy || !status.qdrantAvailable} onChange={(e) => void setDual(e.target.checked)} />
                    <span className="form-check-label">Doppia scrittura: i nuovi documenti vanno anche su Qdrant</span>
                  </label>
                  <button className="btn btn-outline-secondary mt-3" disabled={busy || !status.qdrantAvailable} onClick={() => void reindex()}>Ricostruisci Qdrant da pgvector</button>
                </>
              )}
            </div>
          </div>
        </div>
        <div className="col-lg-6">
          <div className="card h-100">
            <div className="card-header"><h3 className="card-title">Sistema</h3></div>
            <div className="card-body">
              {info && (
                <dl className="row mb-0">
                  <dt className="col-5">Modalita' AI</dt>
                  <dd className="col-7">{info.aiMode === 'fake' ? <span className="badge bg-yellow-lt">demo (senza OpenAI)</span> : <span className="badge bg-green-lt">openai</span>}</dd>
                  <dt className="col-5">Modello embedding</dt><dd className="col-7">{info.embeddingModel}</dd>
                  <dt className="col-5">Provider chat</dt><dd className="col-7">{info.chatProvider}</dd>
                  <dt className="col-5">Modello chat</dt><dd className="col-7">{info.chatModel || '-'}</dd>
                  <dt className="col-5">Indice attivo</dt><dd className="col-7">{info.activeIndex}</dd>
                </dl>
              )}
            </div>
          </div>
        </div>
      </div>

      <EvalPanel />

      <Benchmark />
    </>
  )
}

function Benchmark() {
  const [dataset, setDataset] = useState<'synthetic' | 'real'>('synthetic')
  const [size, setSize] = useState(5000)
  const [queries, setQueries] = useState(100)
  const [k, setK] = useState(10)
  const [concurrency, setConcurrency] = useState(4)
  const [job, setJob] = useState<BenchJob | null>(null)
  const [error, setError] = useState<string | null>(null)
  const timer = useRef<number | null>(null)

  const poll = useCallback(async () => {
    try {
      const j = await api<BenchJob | null>('/api/admin/benchmark')
      setJob(j)
      if (j && j.status === 'RUNNING') timer.current = window.setTimeout(() => void poll(), 1000)
    } catch (e) {
      setError((e as Error).message)
    }
  }, [])

  useEffect(() => {
    void poll()
    return () => { if (timer.current) window.clearTimeout(timer.current) }
  }, [poll])

  async function start() {
    setError(null)
    try {
      await api('/api/admin/benchmark', { method: 'POST', body: { dataset, size, queries, k, concurrency } })
      void poll()
    } catch (e) {
      setError((e as Error).message)
    }
  }

  const running = job?.status === 'RUNNING'
  const result = job?.result

  return (
    <div className="card">
      <div className="card-header"><h3 className="card-title">Benchmark pgvector e Qdrant</h3></div>
      <div className="card-body">
        <div className="text-secondary mb-3">
          Stesso corpus, stessi vettori, stesse query, stesso top-k. Il recall e' misurato contro la ricerca esatta; la latenza e' quella vista dall'applicazione.
        </div>
        {error && <div className="alert alert-danger">{error}</div>}
        <div className="row g-3 align-items-end">
          <div className="col-md-3">
            <label className="form-label">Dati</label>
            <select className="form-select" value={dataset} onChange={(e) => setDataset(e.target.value as 'synthetic' | 'real')} disabled={running}>
              <option value="synthetic">Sintetici (grandi, clusterizzati)</option>
              <option value="real">Reali (i tuoi chunk)</option>
            </select>
          </div>
          {dataset === 'synthetic' && (
            <div className="col-md-2"><label className="form-label">Vettori</label>
              <input type="number" className="form-control" min={500} max={20000} step={500} value={size} onChange={(e) => setSize(Number(e.target.value))} disabled={running} /></div>
          )}
          <div className="col-md-2"><label className="form-label">Query</label>
            <input type="number" className="form-control" min={10} max={500} value={queries} onChange={(e) => setQueries(Number(e.target.value))} disabled={running} /></div>
          <div className="col-md-1"><label className="form-label">Top-k</label>
            <input type="number" className="form-control" min={1} max={50} value={k} onChange={(e) => setK(Number(e.target.value))} disabled={running} /></div>
          <div className="col-md-2"><label className="form-label">Client paralleli</label>
            <input type="number" className="form-control" min={1} max={8} value={concurrency} onChange={(e) => setConcurrency(Number(e.target.value))} disabled={running} /></div>
          <div className="col-md-2"><button className="btn btn-primary w-100" onClick={() => void start()} disabled={running}>{running ? 'In corso...' : 'Avvia'}</button></div>
        </div>

        {running && job && (
          <div className="mt-3">
            <div className="small mb-1">{job.message} ({job.percent}%)</div>
            <div className="progress"><div className="progress-bar" style={{ width: `${job.percent}%` }} /></div>
          </div>
        )}
        {job?.status === 'FAILED' && <div className="alert alert-danger mt-3">{job.error}</div>}

        {result && (
          <div className="mt-4">
            <div className="text-secondary small mb-3">
              {result.dataset === 'synthetic' ? 'Sintetici' : 'Reali'}: {result.size.toLocaleString('it-IT')} vettori x {result.dims} dimensioni · {result.queries} query · top-{result.k} ·
              ricerca esatta ~{ms(result.exactMsPerQuery)} ms/query. {result.notes}
            </div>
            {result.engines.map((e) => <EngineTable key={e.engine} engine={e} />)}
          </div>
        )}
      </div>
    </div>
  )
}

function EngineTable({ engine }: { engine: BenchEngine }) {
  if (!engine.available) {
    return <div className="alert alert-secondary"><strong>{engine.engine}</strong>: {engine.note}</div>
  }
  return (
    <div className="mb-4">
      <h4>{engine.engine}{engine.buildMs != null && <span className="text-secondary small ms-2">costruzione: {Math.round(engine.buildMs)} ms</span>}</h4>
      <div className="table-responsive">
        <table className="table table-sm">
          <thead><tr><th>ef</th><th>Recall@k</th><th>p50 ms</th><th>p95 ms</th><th>p99 ms</th><th>media ms</th></tr></thead>
          <tbody>
            {engine.sweep.map((p) => (
              <tr key={p.ef}>
                <td>{p.ef}</td>
                <td>
                  <div className="d-flex align-items-center gap-2">
                    <div className="progress flex-fill" style={{ maxWidth: 120 }}><div className="progress-bar bg-green" style={{ width: `${p.recallAtK * 100}%` }} /></div>
                    {(p.recallAtK * 100).toFixed(1)}%
                  </div>
                </td>
                <td>{ms(p.latency.p50Ms)}</td><td>{ms(p.latency.p95Ms)}</td><td>{ms(p.latency.p99Ms)}</td><td>{ms(p.latency.meanMs)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {engine.concurrent && (
        <div className="small">
          <strong>Con {engine.concurrent.clients} client paralleli</strong> ({engine.note}): {ms(engine.concurrent.qps, 1)} query/s · p50 {ms(engine.concurrent.latency.p50Ms)} ms · p95 {ms(engine.concurrent.latency.p95Ms)} ms
        </div>
      )}
    </div>
  )
}

function EvalPanel() {
  const [report, setReport] = useState<EvalReport | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const pct = (v: number) => `${(v * 100).toLocaleString('it-IT', { maximumFractionDigits: 0 })}%`

  async function run() {
    setBusy(true)
    setError(null)
    try {
      setReport(await api<EvalReport>('/api/admin/eval?k=6', { method: 'POST' }))
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="card mb-4">
      <div className="card-header"><h3 className="card-title">Valutazione del recupero</h3></div>
      <div className="card-body">
        <p className="text-secondary">
          Domande sulle lezioni del corso e su un corpus sintetico di documenti di esempio (cartella materiale-esempio), ciascuna
          con il documento atteso. Misura se la ricerca porta in alto il documento giusto
          (non valuta la qualita' della risposta generata). Le domande su documenti non caricati vengono saltate.
        </p>
        <button className="btn btn-primary mb-3" disabled={busy} onClick={() => void run()}>
          {busy ? 'Valutazione in corso...' : 'Esegui la valutazione'}
        </button>
        {error && <div className="alert alert-danger">{error}</div>}
        {report && (
          <>
            <div className="row g-3 mb-3">
              {[['Hit@1', pct(report.hitAt1)], ['Hit@3', pct(report.hitAt3)], [`Hit@${report.k}`, pct(report.hitAtK)],
                ['MRR', report.mrr.toLocaleString('it-IT', { minimumFractionDigits: 2, maximumFractionDigits: 2 })]].map(([l, v]) => (
                <div className="col-6 col-md-3" key={l}><div className="text-secondary small">{l}</div><div className="h2 m-0">{v}</div></div>
              ))}
            </div>
            <div className="text-secondary small mb-2">
              {report.evaluated} domande valutate, {report.skipped} saltate · modello: {report.embeddingModel}
            </div>
            <table className="table table-sm">
              <thead><tr><th>Domanda</th><th>Atteso</th><th>Posizione</th><th>Primo risultato</th></tr></thead>
              <tbody>
                {report.items.map((it) => (
                  <tr key={it.question} className={it.skipped ? 'text-secondary' : ''}>
                    <td>{it.question}</td>
                    <td>{it.expected.join(', ')}</td>
                    <td>{it.skipped ? 'saltata' : it.rank ?? <span className="text-danger">non trovato</span>}</td>
                    <td className="text-truncate" style={{ maxWidth: 260 }}>{it.topFile ?? ''}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </>
        )}
      </div>
    </div>
  )
}
