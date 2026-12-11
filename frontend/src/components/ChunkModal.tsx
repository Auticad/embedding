import { IconBinaryTree2 } from '@tabler/icons-react'
import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../api'
import type { ChunkView } from '../types'
import Modal from './Modal'

/** Mostra il passaggio originale di un chunk (la "fonte") con la sua posizione nel documento. */
export default function ChunkModal({ chunkId, onClose }: { chunkId: string; onClose: () => void }) {
  const [chunk, setChunk] = useState<ChunkView | null>(null)
  const [error, setError] = useState<string | null>(null)
  const navigate = useNavigate()

  useEffect(() => {
    api<ChunkView>(`/api/chunks/${chunkId}`).then(setChunk).catch((e: Error) => setError(e.message))
  }, [chunkId])

  return (
    <Modal title="Fonte" onClose={onClose}>
      {error && <div className="alert alert-danger">{error}</div>}
      {!chunk && !error && <div className="spinner-border spinner-border-sm" />}
      {chunk && (
        <>
          <div className="mb-2">
            <div className="fw-bold">{chunk.filename}</div>
            <div className="text-secondary small">
              {chunk.section && <span>Sezione: {chunk.section} · </span>}
              {chunk.page != null && <span>Pagina {chunk.page} · </span>}
              chunk #{chunk.chunkIndex + 1} · {chunk.tokens} token
            </div>
          </div>
          <div className="p-3 bg-light rounded answer-text" style={{ maxHeight: '50vh', overflow: 'auto' }}>
            {chunk.content}
          </div>
          <div className="mt-3 text-end">
            <button className="btn btn-outline-primary btn-sm" onClick={() => navigate(`/map?chunk=${chunk.id}`)}>
              <IconBinaryTree2 size={16} className="me-1" /> Mostra sulla mappa 3D
            </button>
          </div>
        </>
      )}
    </Modal>
  )
}
