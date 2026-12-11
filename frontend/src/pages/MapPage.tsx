import { useEffect, useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { api } from '../api'
import Map3D from '../components/Map3D'
import SelectedSource from '../components/SelectedSource'
import type { ChunkView, MapData } from '../types'

export default function MapPage() {
  const [params] = useSearchParams()
  const [k, setK] = useState(4)
  const [data, setData] = useState<MapData | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [minSim, setMinSim] = useState(0)
  const [showAll, setShowAll] = useState(false)
  const [gizmo, setGizmo] = useState(true)
  const [hiddenDocs, setHiddenDocs] = useState<Set<string>>(new Set())
  const [selected, setSelected] = useState<string | null>(params.get('chunk'))
  const [chunk, setChunk] = useState<ChunkView | null>(null)

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    api<MapData>(`/api/map?k=${k}`)
      .then((d) => !cancelled && setData(d))
      .catch((e: Error) => !cancelled && setError(e.message))
      .finally(() => !cancelled && setLoading(false))
    return () => { cancelled = true }
  }, [k])

  useEffect(() => {
    if (!selected) { setChunk(null); return }
    api<ChunkView>(`/api/chunks/${selected}`).then(setChunk).catch(() => setChunk(null))
  }, [selected])

  const linked = useMemo(() => {
    if (!data || !selected) return []
    const byId = new Map(data.nodes.map((n) => [n.id, n]))
    return data.edges
      .filter((e) => (e.a === selected || e.b === selected) && e.similarity >= minSim)
      .map((e) => ({ node: byId.get(e.a === selected ? e.b : e.a)!, sim: e.similarity }))
      .filter((x) => x.node)
      .sort((a, b) => b.sim - a.sim)
  }, [data, selected, minSim])

  const docName = (id: string) => data?.documents.find((d) => d.id === id)?.filename ?? ''

  function toggleDoc(id: string) {
    setHiddenDocs((prev) => {
      const next = new Set(prev)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      return next
    })
  }

  return (
    <>
      <div className="page-header mb-3">
        <h2 className="page-title">Mappa 3D dei chunk</h2>
        <div className="text-secondary">
          Ogni punto e' un chunk, colorato per documento. I collegamenti uniscono i chunk piu' simili per significato (similarita' coseno).
          Passa il mouse su un punto per evidenziarli, clicca per aprire la fonte.
        </div>
      </div>
      {error && <div className="alert alert-danger">{error}</div>}

      <div className="row g-3">
        <div className="col-lg-9">
          <div className="map-wrap">
            {loading && <div className="position-absolute top-0 start-0 m-3" style={{ zIndex: 5 }}><span className="spinner-border spinner-border-sm me-2" />Calcolo della mappa...</div>}
            {data && data.nodes.length > 0 && (
              <Map3D data={data} hiddenDocs={hiddenDocs} minSim={minSim} showAllEdges={showAll} selected={selected} onSelect={setSelected} showGizmo={gizmo} />
            )}
            {data && data.nodes.length === 0 && !loading && (
              <div className="d-flex h-100 align-items-center justify-content-center text-secondary">Nessun chunk: carica un documento per vedere la mappa.</div>
            )}
          </div>
          {chunk && (
            <SelectedSource chunk={chunk} filename={chunk.filename}>
              {linked.length > 0 && (
                <>
                  <div className="text-secondary small mt-3 mb-2">Passaggi collegati (similarità)</div>
                  <div className="source-links">
                    {linked.map((l) => (
                      <button key={l.node.id} className="btn btn-outline-secondary text-start source-link" onClick={() => setSelected(l.node.id)}>
                        <div className="source-link-head"><strong>{docName(l.node.documentId)}</strong><span className="badge bg-azure-lt">{l.sim.toFixed(2)}</span></div>
                        <div className="small source-link-label">{l.node.label}</div>
                      </button>
                    ))}
                  </div>
                </>
              )}
            </SelectedSource>
          )}
          {data && (
            <div className="text-secondary small mt-2">
              {data.nodes.length} punti · {data.edges.length} collegamenti · le 3 componenti principali spiegano il {(data.explainedVariance * 100).toFixed(1)}% della varianza ·
              calcolo in {data.computeMs} ms. Le distanze in 3D sono una proiezione: l'affidabilita' sta nei collegamenti, che usano la similarita' reale a 1536 dimensioni.
              {data.truncated && <span className="text-warning"> Mostrati solo i primi chunk (limite di visualizzazione).</span>}
            </div>
          )}
        </div>

        <div className="col-lg-3">
          <div className="card mb-3">
            <div className="card-body">
              <label className="form-label">Vicini per punto: {k}</label>
              <input type="range" className="form-range" min={2} max={8} value={k} onChange={(e) => setK(Number(e.target.value))} />
              <label className="form-label mt-2">Similarita' minima: {minSim.toFixed(2)}</label>
              <input type="range" className="form-range" min={0} max={0.9} step={0.01} value={minSim} onChange={(e) => setMinSim(Number(e.target.value))} />
              <label className="form-check mt-2">
                <input className="form-check-input" type="checkbox" checked={showAll} onChange={(e) => setShowAll(e.target.checked)} />
                <span className="form-check-label">Mostra tutti i collegamenti</span>
              </label>
              <label className="form-check mt-1">
                <input className="form-check-input" type="checkbox" checked={gizmo} onChange={(e) => setGizmo(e.target.checked)} />
                <span className="form-check-label">Assi di orientamento</span>
              </label>
              <div className="text-secondary small mt-1">Gli assi X/Y/Z servono solo a orientarsi mentre ruoti la scena: non hanno significato semantico.</div>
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
