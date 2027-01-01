import { useRef } from 'react'
import type { useAccounts } from '../queries'

/** A api entrega as contas em páginas; aqui a pessoa vê quantas faltam e pede mais. */
export function LoadMoreAccounts({ query }: { query: ReturnType<typeof useAccounts> }) {
  const count = useRef<HTMLParagraphElement>(null)

  async function loadMore() {
    if (query.isFetchingNextPage) {
      return
    }
    const result = await query.fetchNextPage()
    if (!result.hasNextPage) {
      // O botão vai sumir: o foco passa para a contagem
      count.current?.focus()
    }
  }

  if (!query.data || (query.data.pageCount <= 1 && !query.hasNextPage)) {
    return null
  }
  return (
    <div className="load-more">
      <p ref={count} tabIndex={-1} role="status">
        {query.data.items.length} de {query.data.total} contas carregadas
      </p>
      {query.hasNextPage && (
        <button
          type="button"
          className="button button-quiet"
          aria-disabled={query.isFetchingNextPage}
          onClick={() => void loadMore()}
        >
          {query.isFetchingNextPage ? 'Carregando…' : 'Carregar mais contas'}
        </button>
      )}
    </div>
  )
}
