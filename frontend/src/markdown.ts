/**
 * Preparazione del testo di una risposta prima del rendering Markdown.
 * Funzioni pure, senza dipendenze, cosi' si possono verificare da sole.
 */

/** Alcuni modelli racchiudono tutta la risposta in un blocco ```markdown: lo si toglie. */
export function unwrapMarkdownFence(text: string): string {
  const m = text.trim().match(/^```(?:markdown|md)[ \t]*\n([\s\S]*?)\n```$/i)
  return m ? m[1] : text
}

const CODE_SPAN = /(```[\s\S]*?(?:```|$)|`[^`\n]*`)/g

/**
 * Trasforma le citazioni [n] in link speciali [n](cite:n), ma solo fuori dal codice:
 * in un blocco o in un `frammento` di codice, a[1] resta a[1].
 */
export function markCitations(text: string): string {
  return text
    .split(CODE_SPAN)
    .map((part, i) => (i % 2 === 1 ? part : part.replace(/\[(\d{1,3})\](?!\()/g, '[$1](cite:$1)')))
    .join('')
}

export function prepareAnswer(text: string): string {
  return markCitations(unwrapMarkdownFence(text))
}
