import { IconMicrophone, IconMicrophoneOff, IconPlus, IconSend, IconTrash } from '@tabler/icons-react'
import { useCallback, useEffect, useRef, useState, type KeyboardEvent } from 'react'
import { api, sse } from '../api'
import AnswerCard from '../components/AnswerCard'
import Markdown from '../components/Markdown'
import ChunkModal from '../components/ChunkModal'
import type { Card, MessageView, SessionSummary } from '../types'
import { useDictation } from '../useDictation'

interface UiMessage {
  id: string
  role: 'USER' | 'ASSISTANT'
  content: string
  card: Card | null
  title?: string
  streaming?: boolean
}

export default function ChatPage() {
  const [sessions, setSessions] = useState<SessionSummary[]>([])
  const [sessionId, setSessionId] = useState<string | null>(null)
  const [messages, setMessages] = useState<UiMessage[]>([])
  const [input, setInput] = useState('')
  const [interim, setInterim] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [openChunk, setOpenChunk] = useState<string | null>(null)
  const [dictationOn, setDictationOn] = useState(() => localStorage.getItem('dictation.enabled') === 'true')
  const scroller = useRef<HTMLDivElement>(null)
  const abort = useRef<AbortController | null>(null)

  const dictation = useDictation(
    (t) => setInput((v) => (v ? v + ' ' : '') + t),
    setInterim,
  )

  const loadSessions = useCallback(async () => {
    setSessions(await api<SessionSummary[]>('/api/chat/sessions').catch(() => []))
  }, [])

  useEffect(() => {
    void loadSessions()
    return () => abort.current?.abort()
  }, [loadSessions])

  // durante lo streaming segue il testo; a risposta completata mostra l'inizio della card (titolo compreso)
  useEffect(() => {
    const last = messages[messages.length - 1]
    if (last?.role === 'ASSISTANT' && last.card) {
      document.getElementById(`msg-${last.id}`)?.scrollIntoView({ block: 'start' })
    } else {
      scroller.current?.scrollTo({ top: scroller.current.scrollHeight })
    }
  }, [messages])

  async function openSession(id: string) {
    abort.current?.abort()
    setSessionId(id)
    setError(null)
    const list = await api<MessageView[]>(`/api/chat/sessions/${id}/messages`)
    setMessages(list.map((m) => ({ id: m.id, role: m.role, content: m.content, card: m.card })))
  }

  function newChat() {
    abort.current?.abort()
    setSessionId(null)
    setMessages([])
    setError(null)
  }

  async function removeSession(id: string) {
    await api(`/api/chat/sessions/${id}`, { method: 'DELETE' }).catch(() => undefined)
    if (id === sessionId) newChat()
    void loadSessions()
  }

  async function send() {
    const text = input.trim()
    if (!text || busy) return
    if (dictation.listening) dictation.stop()
    setInput('')
    setError(null)
    setBusy(true)
    const userMsg: UiMessage = { id: 'u' + Date.now(), role: 'USER', content: text, card: null }
    const botId = 'a' + Date.now()
    setMessages((m) => [...m, userMsg, { id: botId, role: 'ASSISTANT', content: '', card: null, streaming: true }])
    const patch = (fn: (m: UiMessage) => UiMessage) => setMessages((all) => all.map((m) => (m.id === botId ? fn(m) : m)))

    const ctrl = new AbortController()
    abort.current = ctrl
    try {
      for await (const ev of sse('/api/chat/stream', { body: { sessionId, message: text }, signal: ctrl.signal })) {
        const data = JSON.parse(ev.data)
        if (ev.event === 'session') setSessionId(data.sessionId)
        else if (ev.event === 'title') patch((m) => ({ ...m, title: data.title }))
        else if (ev.event === 'token') patch((m) => ({ ...m, content: m.content + data.text }))
        else if (ev.event === 'card') patch((m) => ({ ...m, card: data as Card, streaming: false }))
        else if (ev.event === 'error') {
          setError(data.message)
          patch((m) => ({ ...m, streaming: false }))
        }
      }
    } catch (e) {
      if ((e as Error).name !== 'AbortError') setError((e as Error).message)
    } finally {
      patch((m) => ({ ...m, streaming: false }))
      setBusy(false)
      void loadSessions()
    }
  }

  function onKey(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault()
      void send()
    }
  }

  function toggleDictation(on: boolean) {
    setDictationOn(on)
    localStorage.setItem('dictation.enabled', String(on))
    if (!on && dictation.listening) dictation.stop()
  }

  return (
    <>
      <div className="mb-3 d-flex justify-content-between align-items-end">
        <div>
          <h2 className="page-title">Chat con i documenti</h2>
          <div className="text-secondary">Le risposte usano solo i passaggi dei tuoi documenti e citano le fonti.</div>
        </div>
        <label className="form-check form-switch m-0" title="Usa il riconoscimento vocale del browser (it-IT)">
          <input className="form-check-input" type="checkbox" checked={dictationOn} onChange={(e) => toggleDictation(e.target.checked)} />
          <span className="form-check-label">Dettatura vocale</span>
        </label>
      </div>

      {dictationOn && (
        <div className="alert alert-warning py-2">
          <strong>Privacy:</strong> la dettatura usa il riconoscimento vocale del browser. In Chrome ed Edge l'audio e' inviato a un servizio esterno al progetto: attivala solo se ti sta bene.
          {!dictation.supported && ' Questo browser non supporta la dettatura vocale.'}
        </div>
      )}

      <div className="chat-layout">
        <div className="card">
          <div className="card-body p-2">
            <button className="btn btn-primary w-100 mb-2" onClick={newChat}><IconPlus size={16} className="me-1" />Nuova chat</button>
            <div className="list-group list-group-flush" style={{ maxHeight: 'calc(100vh - 380px)', overflow: 'auto' }}>
              {sessions.map((s) => (
                <div key={s.id} className={`list-group-item d-flex align-items-center p-1 ${s.id === sessionId ? 'active' : ''}`}>
                  <button className="btn btn-link text-start flex-fill text-truncate p-1" style={{ color: 'inherit' }} onClick={() => void openSession(s.id)}>{s.title}</button>
                  <button className="btn btn-icon btn-sm btn-ghost-danger" aria-label="Elimina" onClick={() => void removeSession(s.id)}><IconTrash size={14} /></button>
                </div>
              ))}
              {!sessions.length && <div className="text-secondary small p-2">Nessuna conversazione.</div>}
            </div>
          </div>
        </div>

        <div className="card">
          <div className="card-body chat-scroll" ref={scroller}>
            {!messages.length && (
              <div className="text-center text-secondary py-5">
                Fai una domanda sui documenti caricati, ad esempio: "Che differenza c'e' tra Flexbox e Grid?"
              </div>
            )}
            {messages.map((m) =>
              m.role === 'USER' ? (
                <div key={m.id} className="d-flex justify-content-end mb-3">
                  <div className="bg-primary text-white rounded px-3 py-2" style={{ maxWidth: '75%', whiteSpace: 'pre-wrap' }}>{m.content}</div>
                </div>
              ) : (
                <div key={m.id} id={`msg-${m.id}`} className="mb-3">
                  {m.card ? (
                    <AnswerCard card={m.card} onOpen={(s) => setOpenChunk(s.chunkId)} />
                  ) : (
                    <div className="card">
                      <div className="card-header"><h3 className="card-title">{m.title ?? 'Sto cercando nei documenti...'}</h3></div>
                      <div className="card-body">
                        <Markdown text={m.content} />
                        {m.streaming && <span className="spinner-border spinner-border-sm ms-2" />}
                      </div>
                    </div>
                  )}
                </div>
              ),
            )}
          </div>
          <div className="card-footer">
            {error && <div className="alert alert-danger py-2">{error}</div>}
            {dictation.error && <div className="text-danger small mb-1">{dictation.error}</div>}
            <div className="input-group">
              <textarea
                className="form-control"
                rows={2}
                placeholder="Scrivi o detta una domanda (Invio per inviare, Maiusc+Invio per andare a capo)"
                value={input + (interim ? (input ? ' ' : '') + interim : '')}
                onChange={(e) => { setInput(e.target.value); setInterim('') }}
                onKeyDown={onKey}
                disabled={busy}
              />
              {dictationOn && dictation.supported && (
                <button className={`btn ${dictation.listening ? 'btn-danger' : 'btn-outline-secondary'}`} title={dictation.listening ? 'Ferma la dettatura' : 'Inizia a dettare'}
                  onClick={() => (dictation.listening ? dictation.stop() : dictation.start())}>
                  {dictation.listening ? <IconMicrophoneOff size={18} /> : <IconMicrophone size={18} />}
                </button>
              )}
              <button className="btn btn-primary" onClick={() => void send()} disabled={busy || !input.trim()}><IconSend size={18} /></button>
            </div>
          </div>
        </div>
      </div>

      {openChunk && <ChunkModal chunkId={openChunk} onClose={() => setOpenChunk(null)} />}
    </>
  )
}
