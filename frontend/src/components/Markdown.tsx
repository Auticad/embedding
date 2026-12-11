import ReactMarkdown, { defaultUrlTransform } from 'react-markdown'
import remarkGfm from 'remark-gfm'
import { prepareAnswer } from '../markdown'
import type { Source } from '../types'

/**
 * Rende in Markdown (con tabelle, elenchi di attivita', testo barrato: GFM) il testo di una risposta.
 * Sicurezza: l'HTML grezzo non viene interpretato, le immagini non vengono caricate (nessuna richiesta
 * verso siti esterni) e i link si aprono in una nuova scheda senza passare il referrer.
 * Le citazioni [n] diventano pulsanti che aprono la fonte; senza fonti (risposta in streaming) restano testo.
 */
export default function Markdown({ text, sources = [], onOpen }: { text: string; sources?: Source[]; onOpen?: (s: Source) => void }) {
  return (
    <div className="answer-text markdown-body">
      <ReactMarkdown
        remarkPlugins={[remarkGfm]}
        urlTransform={(url) => (url.startsWith('cite:') ? url : defaultUrlTransform(url))}
        components={{
          a({ href, children }) {
            if (href?.startsWith('cite:')) {
              const n = Number(href.slice(5))
              const src = sources.find((s) => s.n === n)
              if (src && onOpen) {
                return (
                  <button type="button" className="cite" title={`${src.filename}${src.section ? ' - ' + src.section : ''}`} onClick={() => onOpen(src)}>
                    {n}
                  </button>
                )
              }
              return <span className="cite cite-off">{n}</span>
            }
            return <a href={href} target="_blank" rel="noopener noreferrer nofollow">{children}</a>
          },
          img: () => null,
          table({ children }) {
            return <div className="table-responsive"><table className="table table-sm table-bordered">{children}</table></div>
          },
        }}
      >
        {prepareAnswer(text)}
      </ReactMarkdown>
    </div>
  )
}
