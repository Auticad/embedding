import { GizmoHelper, GizmoViewport, Html, Line, OrbitControls } from '@react-three/drei'
import { Canvas, useThree, type ThreeEvent } from '@react-three/fiber'
import { forceCenter, forceLink, forceManyBody, forceSimulation } from 'd3-force-3d'
import { useEffect, useLayoutEffect, useMemo, useRef, useState, type RefObject } from 'react'
import * as THREE from 'three'
import type { MapData } from '../types'

interface Props {
  data: MapData
  hiddenDocs: Set<string>
  minSim: number
  showAllEdges: boolean
  selected: string | null
  onSelect: (id: string | null) => void
  /** Indicatore X/Y/Z di orientamento nell'angolo, ruota insieme alla camera. Default: acceso. */
  showGizmo?: boolean
  /** Mappa per significato: le posizioni sono gia' definitive (nessuna simulazione a forze) e gli assi hanno etichette. */
  semanticAxes?: { negative: string; positive: string }[]
}

/** Le etichette HTML della scena vanno in un contenitore stabile fuori dal canvas (vedi Map3D). */
type SceneProps = Props & { labels: RefObject<HTMLDivElement | null> }

type Adj = { j: number; sim: number }[]

const AXIS_LEN = 110
const AXIS_COLORS: [string, string, string] = ['#c0392b', '#2e7d32', '#1565c0']
const AXIS_NAMES: [string, string, string] = ['X', 'Y', 'Z']

/** Posizioni finali: parte dalla PCA e le rifinisce con una simulazione a forze (i collegamenti attraggono). */
function layout(data: MapData, fixed: boolean): Float32Array {
  const n = data.nodes.length
  if (fixed) {
    const out = new Float32Array(n * 3)
    data.nodes.forEach((nd, i) => {
      out[i * 3] = nd.x * AXIS_LEN
      out[i * 3 + 1] = nd.y * AXIS_LEN
      out[i * 3 + 2] = nd.z * AXIS_LEN
    })
    return out
  }
  const index = new Map(data.nodes.map((nd, i) => [nd.id, i]))
  const nodes = data.nodes.map((nd) => ({ x: nd.x * 100, y: nd.y * 100, z: nd.z * 100 }))
  const links = data.edges
    .map((e) => ({ source: index.get(e.a)!, target: index.get(e.b)!, sim: e.similarity }))
    .filter((l) => l.source !== undefined && l.target !== undefined)
  const sim = forceSimulation(nodes, 3)
    .force('link', forceLink(links).distance((l: { sim: number }) => 8 + 60 * (1 - Math.max(0, l.sim))).strength(0.35))
    .force('charge', forceManyBody().strength(-7))
    .force('center', forceCenter(0, 0, 0))
    .stop()
  const ticks = n > 1500 ? 120 : 260
  for (let i = 0; i < ticks; i++) sim.tick()
  let max = 1e-6
  for (const p of nodes) max = Math.max(max, Math.abs(p.x), Math.abs(p.y), Math.abs(p.z))
  const out = new Float32Array(n * 3)
  nodes.forEach((p, i) => {
    out[i * 3] = (p.x / max) * 110
    out[i * 3 + 1] = (p.y / max) * 110
    out[i * 3 + 2] = (p.z / max) * 110
  })
  return out
}

function Scene({ data, hiddenDocs, minSim, showAllEdges, selected, onSelect, showGizmo = true, semanticAxes, labels }: SceneProps) {
  const positions = useMemo(() => layout(data, !!semanticAxes), [data, semanticAxes])
  const indexById = useMemo(() => new Map(data.nodes.map((n, i) => [n.id, i])), [data])
  const baseColors = useMemo(() => data.nodes.map((n) => new THREE.Color(n.color)), [data])
  const [hover, setHover] = useState<number | null>(null)
  const mesh = useRef<THREE.InstancedMesh>(null)
  const controls = useThree((s) => s.controls) as { target: THREE.Vector3; update: () => void } | null

  const hidden = useMemo(() => data.nodes.map((n) => hiddenDocs.has(n.documentId)), [data, hiddenDocs])

  const adjacency = useMemo(() => {
    const adj: Adj[] = data.nodes.map(() => [])
    for (const e of data.edges) {
      const a = indexById.get(e.a)
      const b = indexById.get(e.b)
      if (a === undefined || b === undefined || e.similarity < minSim || hidden[a] || hidden[b]) continue
      adj[a].push({ j: b, sim: e.similarity })
      adj[b].push({ j: a, sim: e.similarity })
    }
    adj.forEach((l) => l.sort((x, y) => y.sim - x.sim))
    return adj
  }, [data, indexById, minSim, hidden])

  const selIndex = selected ? (indexById.get(selected) ?? null) : null
  const active = hover ?? selIndex
  const neighbours = useMemo(() => new Map((active !== null ? adjacency[active] : []).map((x) => [x.j, x.sim])), [active, adjacency])

  // matrici e colori delle istanze
  useLayoutEffect(() => {
    const m = mesh.current
    if (!m) return
    const dummy = new THREE.Object3D()
    const white = new THREE.Color('#ffffff')
    const c = new THREE.Color()
    for (let i = 0; i < data.nodes.length; i++) {
      let s = 1.8
      let faded = false
      if (hidden[i]) s = 0
      else if (active !== null) {
        if (i === active) s = 4.2
        else if (neighbours.has(i)) s = 3.0
        else faded = true
      }
      dummy.position.set(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
      dummy.scale.setScalar(s)
      dummy.updateMatrix()
      m.setMatrixAt(i, dummy.matrix)
      c.copy(baseColors[i])
      if (faded) c.lerp(white, 0.82)
      m.setColorAt(i, c)
    }
    m.instanceMatrix.needsUpdate = true
    if (m.instanceColor) m.instanceColor.needsUpdate = true
    m.computeBoundingSphere()
  }, [data, positions, baseColors, hidden, active, neighbours])

  // il click centra la camera sul punto
  useEffect(() => {
    if (selIndex === null || !controls) return
    controls.target.set(positions[selIndex * 3], positions[selIndex * 3 + 1], positions[selIndex * 3 + 2])
    controls.update()
  }, [selIndex, controls, positions])

  const edgeGeometry = useMemo(() => {
    const pts: number[] = []
    const push = (a: number, b: number) =>
      pts.push(positions[a * 3], positions[a * 3 + 1], positions[a * 3 + 2], positions[b * 3], positions[b * 3 + 1], positions[b * 3 + 2])
    if (showAllEdges) {
      adjacency.forEach((list, a) => list.forEach(({ j }) => a < j && push(a, j)))
    }
    const g = new THREE.BufferGeometry()
    g.setAttribute('position', new THREE.Float32BufferAttribute(pts, 3))
    return g
  }, [adjacency, positions, showAllEdges])

  useEffect(() => () => edgeGeometry.dispose(), [edgeGeometry])

  const tipNode = hover !== null ? data.nodes[hover] : null
  const docName = (id: string) => data.documents.find((d) => d.id === id)?.filename ?? ''

  return (
    <>
      <color attach="background" args={['#ffffff']} />
      <ambientLight intensity={1.6} />
      <directionalLight position={[120, 160, 200]} intensity={1.6} />
      <OrbitControls makeDefault enableDamping dampingFactor={0.12} />


      {active !== null &&
        adjacency[active].map(({ j, sim }) => (
          <Line
            key={`${active}-${j}`}
            points={[
              [positions[active * 3], positions[active * 3 + 1], positions[active * 3 + 2]],
              [positions[j * 3], positions[j * 3 + 1], positions[j * 3 + 2]],
            ]}
            color="#1d273b"
            lineWidth={1 + 3 * Math.max(0, Math.min(1, sim))}
            transparent
            opacity={0.9}
          />
        ))}

      <instancedMesh
        ref={mesh}
        args={[undefined, undefined, data.nodes.length]}
        onPointerMove={(e: ThreeEvent<PointerEvent>) => {
          e.stopPropagation()
          const id = e.instanceId ?? null
          if (id !== null && !hidden[id]) setHover(id)
        }}
        onPointerOut={() => setHover(null)}
        onClick={(e: ThreeEvent<MouseEvent>) => {
          e.stopPropagation()
          const id = e.instanceId
          if (id !== undefined && !hidden[id]) onSelect(data.nodes[id].id)
        }}
      >
        <sphereGeometry args={[1, 14, 14]} />
        <meshStandardMaterial roughness={0.45} metalness={0.05} />
      </instancedMesh>

      {active !== null &&
        [...neighbours.entries()].slice(0, 8).map(([j, sim]) => (
          <Html portal={labels as RefObject<HTMLElement>} key={j} position={[positions[j * 3], positions[j * 3 + 1], positions[j * 3 + 2]]} center style={{ pointerEvents: 'none' }}>
            <div className="map-tip" style={{ transform: 'translateY(-16px)' }}>{sim.toFixed(2)}</div>
          </Html>
        ))}

      {tipNode && hover !== null && (
        <Html portal={labels as RefObject<HTMLElement>} position={[positions[hover * 3], positions[hover * 3 + 1], positions[hover * 3 + 2]]} center zIndexRange={[20, 0]} style={{ pointerEvents: 'none' }}>
          <div className="map-tip" style={{ transform: 'translateY(-34px)' }}>
            <strong>{docName(tipNode.documentId)}</strong>
            {tipNode.section ? ` · ${tipNode.section}` : ''}
            <div className="text-secondary">{tipNode.label.slice(0, 70)}</div>
          </div>
        </Html>
      )}
      {semanticAxes?.map((ax, a) => {
        const end = (sign: number): [number, number, number] => [a === 0 ? sign * AXIS_LEN : 0, a === 1 ? sign * AXIS_LEN : 0, a === 2 ? sign * AXIS_LEN : 0]
        return (
          <group key={a}>
            <Line points={[end(-1), end(1)]} color={AXIS_COLORS[a]} lineWidth={1.4} transparent opacity={0.55} />
            <Html portal={labels as RefObject<HTMLElement>} key="pos" position={end(1.06)} center style={{ pointerEvents: 'none' }}>
              <div className="axis-label" style={{ borderColor: AXIS_COLORS[a] }}>{AXIS_NAMES[a]} + {ax.positive}</div>
            </Html>
            <Html portal={labels as RefObject<HTMLElement>} key="neg" position={end(-1.06)} center style={{ pointerEvents: 'none' }}>
              <div className="axis-label" style={{ borderColor: AXIS_COLORS[a] }}>{AXIS_NAMES[a]} − {ax.negative}</div>
            </Html>
          </group>
        )
      })}

      <lineSegments geometry={edgeGeometry}>
        <lineBasicMaterial color="#8d99a8" transparent opacity={0.28} />
      </lineSegments>
      {showGizmo && (
        <GizmoHelper alignment="bottom-right" margin={[72, 72]}>
          <GizmoViewport axisColors={AXIS_COLORS} labelColor="#1c1c1c" labels={AXIS_NAMES} hideNegativeAxes />
        </GizmoHelper>
      )}
    </>
  )
}

export default function Map3D(props: Props) {
  // Con il contenitore predefinito di drei (il padre del canvas) le etichette HTML generavano un errore
  // "removeChild" a ogni cambio di pagina e la prima etichetta andava persa: con un contenitore proprio no.
  const labels = useRef<HTMLDivElement>(null)
  return (
    <>
      <Canvas camera={{ position: props.semanticAxes ? [150, 95, 250] : [0, 0, 175], fov: 50, near: 0.5, far: 3000 }} onPointerMissed={() => props.onSelect(null)} dpr={[1, 2]}>
        <Scene {...props} labels={labels} />
      </Canvas>
      <div ref={labels} className="map-labels" />
    </>
  )
}
