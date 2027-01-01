import { formatDateTime } from '../dates'
import { notificationText } from '../messages'
import { useNotifications } from '../queries'
import { useListPage } from '../useListPage'
import { Pager } from './Pager'
import { QueryView } from './QueryView'

export function Notifications({ accountId, transferredAt }: { accountId: string; transferredAt: number }) {
  const [page, setPage] = useListPage(transferredAt)
  const query = useNotifications(accountId, page, transferredAt)
  const total = query.data?.totalItems
  return (
    <section className="card" aria-labelledby="notifications-title">
      <div className="card-head">
        <h2 id="notifications-title">Notificações</h2>
        {/* Muda quando chega uma nova, e o leitor de tela avisa */}
        <p className="muted" role="status">
          {total !== undefined && total > 0 && (total === 1 ? '1 notificação' : `${total} notificações`)}
        </p>
      </div>
      <QueryView query={query} loading="Carregando as notificações…">
        {(data) =>
          data.totalItems === 0 ? (
            <p className="empty">Nenhuma notificação. Os avisos das transferências chegam aqui em instantes.</p>
          ) : (
            <>
              <ul className="rows" aria-busy={query.isPlaceholderData}>
                {data.items.map((item) => {
                  const text = notificationText(item)
                  return (
                    <li key={item.id} className={`notification ${item.type === 'TRANSFER_REJECTED' ? 'rejected' : ''}`}>
                      <strong>{text.title}</strong>
                      <span>{text.detail}</span>
                      <time className="muted" dateTime={item.createdAt}>
                        {formatDateTime(item.createdAt)}
                      </time>
                    </li>
                  )
                })}
              </ul>
              <Pager
                label="Páginas das notificações"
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
