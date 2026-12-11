import { useEffect, useMemo, useState } from 'react'
import { api } from '../api'
import Map3D from '../components/Map3D'
import SelectedSource from '../components/SelectedSource'
import type { ChunkView, MapData, SemanticMapData } from '../types'
import examples from '../semanticExamples.json'

interface AxisInput { negative: string; positive: string }

const AXIS_NAMES = ['X', 'Y', 'Z']
const AXIS_COLORS = ['#c0392b', '#2e7d32', '#1565c0']

interface Example { id: string; title: string; level: string; goal: string; axes: AxisInput[]; expect: string; caution: string }
const EXAMPLES = examples as Example[]
const LEVELS = ['base', 'intermedio', 'avanzato', 'didattico']
const EMPTY: AxisInput = { negative: '', positive: '' }
// porta qualsiasi esempio a 3 assi: gli assi non usati restano vuoti
const toThree = (ax: AxisInput[]): AxisInput[] => [0, 1, 2].map((i) => ({ ...(ax[i] ?? EMPTY) }))

export default function SemanticMapPage() {
  const [axes, setAxes] = useState<AxisInput[]>(toThree(EXAMPLES[0].axes))
  const [data, setData] = useState<SemanticMapData | null>(null)
  const [used, setUsed] = useState<AxisInput[]>([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [hiddenDocs, setHiddenDocs] = useState<Set<string>>(new Set())
  const [selected, setSelected] = useState<string | null>(null)
  const [example, setExample] = useState<Example | null>(EXAMPLES[0])
  const [chunk, setChunk] = useState<ChunkView | null>(null)

  useEffect(() => {
    if (!selected) { setChunk(null); return }
    api<ChunkView>(`/api/chunks/${selected}`).then(setChunk).catch(() => setChunk(null))
  }, [selected])

  const filled = axes.filter((a) => a.negative.trim() && a.positive.trim())

  async function compute() {
    setLoading(true)
    setError(null)
    setSelected(null)
    try {
      const body = { axes: filled.map((a) => ({ negative: a.negative.trim(), positive: a.positive.trim() })) }
      setData(await api<SemanticMapData>('/api/map/semantic', { method: 'POST', body }))
      setUsed(filled)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setLoading(false)
    }
  }

  // la mappa 3D riusa il componente esistente: nessun collegamento, posizioni gia' definitive
  const mapData: MapData | null = useMemo(
    () => data && { nodes: data.nodes, edges: [], documents: data.documents, truncated: data.truncated, neighbours: 0, explainedVariance: 0, computeMs: data.computeMs },
    [data],
  )

  function set(i: number, key: keyof AxisInput, v: string) {
    setAxes((prev) => prev.map((a, j) => (j === i ? { ...a, [key]: v } : a)))
  }
  function toggleDoc(id: string) {
    setHiddenDocs((prev) => {
      const next = new Set(prev)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      return next
    })
  }
  const pct = (v: number) => `${(v * 100).toLocaleString('it-IT', { maximumFractionDigits: 1 })}%`
  const docName = (id: string) => data?.documents.find((d) => d.id === id)?.filename ?? ''

  return (
    <>
      <div className="page-header mb-3">
        <h2 className="page-title">Mappa per significato <span className="badge bg-yellow-lt align-middle">sperimentale</span></h2>
        <div className="text-secondary">
          Ogni asse e' definito da due poli che scrivi tu. La posizione di un chunk su un asse dice quanto e' vicino a un polo rispetto all'altro
          (0 = a meta' strada). Non c'e' proiezione automatica ne' simulazione: dove finisce un punto dipende solo dalle frasi che scegli.
        </div>
      </div>
      {error && <div className="alert alert-danger">{error}</div>}

      <div className="row g-3">
        <div className="col-lg-9">
          <div className="card mb-3">
            <div className="card-body">
              {axes.map((a, i) => (
                <div className="row g-2 align-items-center mb-2" key={i}>
                  <div className="col-auto"><span className="badge" style={{ background: AXIS_COLORS[i], color: '#fff' }}>{AXIS_NAMES[i]}</span></div>
                  <div className="col">
                    <input className="form-control" placeholder="Polo − (sinistra)" value={a.negative} maxLength={200} onChange={(e) => set(i, 'negative', e.target.value)} />
                  </div>
                  <div className="col-auto text-secondary">⟷</div>
                  <div className="col">
                    <input className="form-control" placeholder="Polo + (destra)" value={a.positive} maxLength={200} onChange={(e) => set(i, 'positive', e.target.value)} />
                  </div>
                </div>
              ))}
              <div className="d-flex gap-2 mt-2">
                <button className="btn btn-primary" disabled={loading || filled.length === 0} onClick={() => void compute()}>
                  {loading ? 'Calcolo...' : 'Calcola la mappa'}
                </button>
                <select
                  className="form-select w-auto"
                  value={example?.id ?? ''}
                  onChange={(e) => {
                    const ex = EXAMPLES.find((x) => x.id === e.target.value) ?? null
                    setExample(ex)
                    if (ex) setAxes(toThree(ex.axes))
                  }}
                >
                  <option value="">Esempi sul corso...</option>
                  {LEVELS.map((lv) => (
                    <optgroup key={lv} label={lv[0].toUpperCase() + lv.slice(1)}>
                      {EXAMPLES.map((x, i) => x.level === lv && <option key={x.id} value={x.id}>{i + 1}. {x.title}</option>)}
                    </optgroup>
                  ))}
                </select>
                <button className="btn btn-outline-secondary" onClick={() => { setExample(null); setAxes(toThree([])) }}>Svuota</button>
              </div>
              {example && (
                <div className="alert alert-info mt-3 mb-0 small">
                  <div className="fw-bold mb-1">{example.title}</div>
                  <div><strong>Obiettivo.</strong> {example.goal}</div>
                  <div><strong>Cosa aspettarsi</strong> (ipotesi da verificare): {example.expect}</div>
                  <div><strong>Attenzione.</strong> {example.caution}</div>
                </div>
              )}
              <div className="text-secondary small mt-2">
                Usa frasi descrittive, non singole parole: i poli vengono trasformati in vettori con lo stesso modello dei documenti.
                Lascia vuoti gli assi che non servono (valgono 0). Ogni calcolo consuma pochi token di embedding.
              </div>
            </div>
          </div>

          <div className="map-wrap tall">
            {loading && <div className="position-absolute top-0 start-0 m-3" style={{ zIndex: 5 }}><span className="spinner-border spinner-border-sm me-2" />Calcolo...</div>}
            {mapData && mapData.nodes.length > 0 && (
              <Map3D data={mapData} hiddenDocs={hiddenDocs} minSim={0} showAllEdges={false} selected={selected} onSelect={setSelected} semanticAxes={used} />
            )}
            {!mapData && !loading && (
              <div className="d-flex h-100 align-items-center justify-content-center text-secondary px-4 text-center">
                Scegli i poli e premi "Calcola la mappa".
              </div>
            )}
            {mapData && mapData.nodes.length === 0 && !loading && (
              <div className="d-flex h-100 align-items-center justify-content-center text-secondary">Nessun chunk: carica un documento.</div>
            )}
          </div>

          {chunk && <SelectedSource chunk={chunk} filename={chunk.filename || docName(chunk.documentId)} />}

          {data && data.nodes.length > 0 && (
            <div className="mt-3">
              {data.warnings.map((w) => <div key={w} className="alert alert-warning py-2 mb-2">{w}</div>)}
              <table className="table table-sm">
                <thead><tr><th>Asse</th><th>Poli</th><th>Varianza lungo l'asse</th><th>Somiglianza tra i poli</th></tr></thead>
                <tbody>
                  {data.axes.map((ax, i) => (
                    <tr key={i}>
                      <td><strong style={{ color: AXIS_COLORS[i] }}>{AXIS_NAMES[i]}</strong></td>
                      <td>{ax.negative} <span className="text-secondary">⟷</span> {ax.positive}</td>
                      <td>{pct(ax.explainedVariance)}</td>
                      <td>{ax.poleSimilarity.toLocaleString('it-IT', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <div className="text-secondary small">
                {data.nodes.length} punti · modello {data.embeddingModel} · calcolo in {data.computeMs} ms.
                «Varianza lungo l'asse» e' la quota della variabilita' dei chunk che l'asse cattura: valori di pochi punti percentuali sono normali in 1536 dimensioni,
                ma se un asse e' vicino a 0% non separa nulla. I punti oltre il bordo (98° percentile) sono bloccati sul bordo.
                {data.truncated && <span className="text-warning"> Mostrati solo i primi chunk (limite di visualizzazione).</span>}
              </div>
            </div>
          )}
        </div>

        <div className="col-lg-3">
          <div className="card mb-3">
            <div className="card-header"><h3 className="card-title">Come leggerla</h3></div>
            <div className="card-body small">
              <p>Una sola direzione cattura solo una piccola parte dell'informazione di un chunk: la mappa mostra la posizione rispetto ai poli scelti, non la somiglianza complessiva.</p>
              <p className="mb-0">Il risultato cambia se cambi le frasi. E' un esperimento per esplorare il significato, non una misura: prova formulazioni diverse e confrontale.</p>
            </div>
          </div>

          <div className="card mb-3">
            <div className="card-header"><h3 className="card-title">Documenti</h3></div>
            <div className="list-group list-group-flush" style={{ maxHeight: 340, overflow: 'auto' }}>
              {data?.documents.map((d) => (
                <label key={d.id} className="list-group-item d-flex align-items-center gap-2">
                  <input className="form-check-input m-0" type="checkbox" checked={!hiddenDocs.has(d.id)} onChange={() => toggleDoc(d.id)} />
                  <span className="dot m-0" style={{ background: d.color }} />
                  <span className="text-truncate flex-fill" title={d.filename}>{d.filename}</span>
                  <span className="badge bg-secondary-lt">{d.chunks}</span>
                </label>
              ))}
            </div>
          </div>
        </div>
      </div>
    </>
  )
}
