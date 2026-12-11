import { useCallback, useEffect, useRef, useState } from 'react'

// Tipi minimi della Web Speech API (non presenti in lib.dom)
interface SpeechResultLike { isFinal: boolean; 0: { transcript: string } }
interface SpeechEventLike { resultIndex: number; results: ArrayLike<SpeechResultLike> }
interface RecognitionLike {
  lang: string
  continuous: boolean
  interimResults: boolean
  onresult: ((e: SpeechEventLike) => void) | null
  onend: (() => void) | null
  onerror: ((e: { error: string }) => void) | null
  start: () => void
  stop: () => void
}
type RecognitionCtor = new () => RecognitionLike

function ctor(): RecognitionCtor | null {
  const w = window as unknown as { SpeechRecognition?: RecognitionCtor; webkitSpeechRecognition?: RecognitionCtor }
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null
}

/**
 * Dettatura vocale con la Web Speech API del browser (lingua it-IT).
 * ATTENZIONE alla privacy: in Chrome/Edge l'audio viene inviato al servizio di riconoscimento del browser
 * (esterno all'app). Per questo la funzione e' disattivata di default e va abilitata esplicitamente.
 */
export function useDictation(onFinal: (text: string) => void, onInterim: (text: string) => void) {
  const supported = ctor() !== null
  const [listening, setListening] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const rec = useRef<RecognitionLike | null>(null)
  const cbFinal = useRef(onFinal)
  const cbInterim = useRef(onInterim)
  cbFinal.current = onFinal
  cbInterim.current = onInterim

  const stop = useCallback(() => rec.current?.stop(), [])

  const start = useCallback(() => {
    const C = ctor()
    if (!C) return
    setError(null)
    const r = new C()
    r.lang = 'it-IT'
    r.continuous = true
    r.interimResults = true
    r.onresult = (e) => {
      let interim = ''
      for (let i = e.resultIndex; i < e.results.length; i++) {
        const res = e.results[i]
        if (res.isFinal) cbFinal.current(res[0].transcript.trim())
        else interim += res[0].transcript
      }
      cbInterim.current(interim)
    }
    r.onerror = (e) => {
      setError(e.error === 'not-allowed' ? 'Permesso al microfono negato' : e.error === 'no-speech' ? 'Nessun parlato rilevato' : `Errore dettatura: ${e.error}`)
    }
    r.onend = () => {
      setListening(false)
      cbInterim.current('')
    }
    rec.current = r
    r.start()
    setListening(true)
  }, [])

  useEffect(() => () => rec.current?.stop(), [])

  return { supported, listening, error, start, stop }
}
