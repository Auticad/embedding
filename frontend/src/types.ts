export interface Me {
  id: string
  username: string
  role: 'ADMIN' | 'USER'
}

export interface ChunkPreview {
  index: number
  section: string | null
  page: number | null
  tokens: number
  text: string
}

export interface StagePreview {
  id: string
  filename: string
  type: string
  sizeBytes: number
  pageCount: number | null
  sections: number
  estimatedChunks: number
  estimatedTokens: number
  estimatedCostUsd: number
  embeddingModel: string
  textPreview: string
  outline: string[]
  firstChunks: ChunkPreview[]
}

export interface DocSummary {
  id: string
  filename: string
  type: string
  sizeBytes: number
  status: 'STAGED' | 'PROCESSING' | 'READY' | 'FAILED'
  error: string | null
  pageCount: number | null
  chunkCount: number
  tokenCount: number
  createdAt: string
  outline: string[]
  preview: string
}

export interface ChunkView {
  id: string
  documentId: string
  filename: string
  chunkIndex: number
  section: string | null
  page: number | null
  content: string
  tokens: number
}

export interface Source {
  n: number
  chunkId: string
  documentId: string
  filename: string
  section: string | null
  page: number | null
  score: number
  snippet: string
  cited: boolean
}

export interface Card {
  title: string
  answer: string
  grounded: boolean
  internalSources: Source[]
  externalSources: unknown[]
  tools: string[]
}

export interface SessionSummary {
  id: string
  title: string
  createdAt: string
}

export interface MessageView {
  id: string
  role: 'USER' | 'ASSISTANT'
  content: string
  card: Card | null
  createdAt: string
}

export interface MapNode {
  id: string
  documentId: string
  chunkIndex: number
  section: string | null
  page: number | null
  label: string
  x: number
  y: number
  z: number
  color: string
}

export interface MapEdge {
  a: string
  b: string
  similarity: number
}

export interface MapDoc {
  id: string
  filename: string
  color: string
  chunks: number
}

export interface MapData {
  nodes: MapNode[]
  edges: MapEdge[]
  documents: MapDoc[]
  truncated: boolean
  neighbours: number
  explainedVariance: number
  computeMs: number
}

export interface VectorStatus {
  requested: string
  effective: string
  dualWrite: boolean
  qdrantAvailable: boolean
  pgvectorCount: number
  qdrantCount: number | null
  fallback: boolean
}

export interface SystemInfo {
  aiMode: string
  embeddingModel: string
  activeIndex: string
  qdrantAvailable: boolean
  chatProvider: string
  chatModel: string
}

export interface Latency {
  p50Ms: number
  p95Ms: number
  p99Ms: number
  meanMs: number
}

export interface BenchPoint {
  ef: number
  recallAtK: number
  latency: Latency
}

export interface BenchEngine {
  engine: string
  available: boolean
  note: string | null
  buildMs: number | null
  sweep: BenchPoint[]
  concurrent: { clients: number; qps: number; latency: Latency } | null
}

export interface BenchResult {
  dataset: string
  size: number
  dims: number
  queries: number
  k: number
  exactMsPerQuery: number
  engines: BenchEngine[]
  notes: string
}

export interface BenchJob {
  id: string
  status: 'RUNNING' | 'DONE' | 'FAILED'
  percent: number
  message: string
  result: BenchResult | null
  error: string | null
}

export interface EvalItem { question: string; expected: string[]; skipped: boolean; rank: number | null; topFile: string | null; topScore: number }
export interface EvalReport {
  total: number; evaluated: number; skipped: number; k: number
  hitAt1: number; hitAt3: number; hitAtK: number; mrr: number
  embeddingModel: string; items: EvalItem[]
}

export interface SemanticAxisInfo {
  negative: string; positive: string
  explainedVariance: number; poleSimilarity: number
  scale: number; min: number; max: number
}
export interface SemanticMapData {
  nodes: MapNode[]
  documents: MapDoc[]
  axes: SemanticAxisInfo[]
  axisCosines: number[]
  warnings: string[]
  truncated: boolean
  embeddingModel: string
  computeMs: number
}
