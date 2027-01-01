import { formatDateTime } from '../dates'
import { statementTitle } from '../messages'
import { formatSignedCents } from '../money'
import { useStatement } from '../queries'
import { useListPage } from '../useListPage'
import { Pager } from './Pager'
import { QueryView } from './QueryView'

export function Statement({ accountId, transferredAt }: { accountId: string; transferredAt: number }) {
  const [page, setPage] = useListPage(transferredAt)
  const query = useStatement(accountId, page)
  return (
    <section className="card" aria-labelledby="statement-title">
      <h2 id="statement-title">Extrato</h2>
      <QueryView query={query} loading="Carregando o extrato…">
        {(data) =>
          data.totalItems === 0 ? (
            <p className="empty">Nenhum movimento ainda. Depósitos e transferências aparecem aqui.</p>
          ) : (
            <>
              <ul className="rows" aria-busy={query.isPlaceholderData}>
                {data.items.map((item) => (
                  <li key={item.id} className="row">
                    <span className={`direction ${item.amountCents < 0 ? 'out' : 'in'}`} aria-hidden="true">
                      {item.amountCents < 0 ? '↑' : '↓'}
                    </span>
                    <span className="row-text">
                      <span>{statementTitle(item)}</span>
                      {item.counterpartyName && (
                        <span className="counterparty">
                          {item.amountCents < 0 ? 'Para' : 'De'} {item.counterpartyName}
                        </span>
                      )}
                      <time className="muted" dateTime={item.createdAt}>
                        {formatDateTime(item.createdAt)}
                      </time>
                    </span>
                    <span className={`amount ${item.amountCents < 0 ? 'out' : 'in'}`}>
                      {formatSignedCents(item.amountCents)}
                    </span>
                  </li>
                ))}
              </ul>
              <Pager
                label="Páginas do extrato"
                page={page}
                size={data.size}
                totalItems={data.totalItems}
                onChange={setPage}
              />
            </>
          )
        }
      </QueryView>
    </section>
  )
}
