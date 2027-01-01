import { useRef, type ReactNode } from 'react'
import { messageForError } from '../messages'

interface Props<T> {
  query: { data: T | undefined; error: unknown; isError: boolean; isFetching: boolean; refetch: () => Promise<unknown> }
  loading: string
  children: (data: T) => ReactNode
}

/** Carregando, erro e dados. Se só a atualização falhar, os dados antigos continuam na tela com um aviso. */
export function QueryView<T>({ query, loading, children }: Props<T>) {
  const box = useRef<HTMLDivElement>(null)

  function retry() {
    // O botão some durante a nova tentativa; sem isto, o foco voltaria ao início da página
    box.current?.focus()
    void query.refetch()
  }

  const failure = query.isError && (
    <div className="notice" role="alert">
      <p>
        {messageForError(query.error)}
        {query.data !== undefined && ' Os dados abaixo podem estar desatualizados.'}
      </p>
      <button type="button" className="button button-quiet" onClick={retry}>
        Tentar de novo
      </button>
    </div>
  )

  return (
    <div ref={box} tabIndex={-1} className="query-view">
      {failure}
      {query.data !== undefined && children(query.data)}
      {query.data === undefined && !query.isError && (
        <p className="loading" role="status">
          {loading}
        </p>
      )}
    </div>
  )
}
