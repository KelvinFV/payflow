import { useState } from 'react'
import type { Account } from '../api'
import { formatCents } from '../money'
import { useAccount } from '../queries'
import { FocusHeading } from './FocusHeading'
import { Notifications } from './Notifications'
import { QueryView } from './QueryView'
import { Statement } from './Statement'
import { TransferFlow } from './TransferFlow'

export function AccountView({ account: picked, onLeave }: { account: Account; onLeave: () => void }) {
  const query = useAccount(picked)
  const [transfer, setTransfer] = useState<'untouched' | 'open' | 'closed'>('untouched')
  const [transferredAt, setTransferredAt] = useState(0)

  return (
    <div className="account">
      <div className="account-main">
        <QueryView query={query} loading="Carregando a conta…">
          {(account) => (
            <section className="balance-card">
              <div className="balance-top">
                <div>
                  <FocusHeading level={1}>{account.holderName}</FocusHeading>
                  <p>CPF {account.maskedDocument}</p>
                </div>
                <button type="button" className="button button-on-dark" onClick={onLeave}>
                  Trocar de conta
                </button>
              </div>
              <div className="balance-bottom">
                <p role="status">
                  <span className="balance-label">Saldo disponível</span>{' '}
                  <span className="balance-value">{formatCents(account.balanceCents)}</span>
                </p>
                {transfer !== 'open' && (
                  <button
                    type="button"
                    className="button button-light"
                    // Ao fechar a transferência, o foco volta para o botão que a abriu
                    autoFocus={transfer === 'closed'}
                    onClick={() => setTransfer('open')}
                  >
                    Nova transferência
                  </button>
                )}
              </div>
            </section>
          )}
        </QueryView>
        {transfer === 'open' && (
          <TransferFlow
            payer={query.data}
            onAnswer={() => setTransferredAt(Date.now())}
            onClose={() => setTransfer('closed')}
          />
        )}
        <Statement accountId={picked.id} transferredAt={transferredAt} />
      </div>
      <Notifications accountId={picked.id} transferredAt={transferredAt} />
    </div>
  )
}
