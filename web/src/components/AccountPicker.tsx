import type { Account } from '../api'
import { formatCents } from '../money'
import { useAccounts } from '../queries'
import { FocusHeading } from './FocusHeading'
import { LoadMoreAccounts } from './LoadMoreAccounts'
import { QueryView } from './QueryView'

interface Props {
  focusOnMount: boolean
  onPick: (account: Account) => void
}

export function AccountPicker({ focusOnMount, onPick }: Props) {
  const accounts = useAccounts()
  return (
    <div className="picker">
      <FocusHeading level={1} focus={focusOnMount}>
        Escolha uma conta
      </FocusHeading>
      <p className="lead">Entre em qualquer uma para ver o saldo, o extrato e transferir para as outras.</p>
      <QueryView query={accounts} loading="Carregando as contas…">
        {({ items }) => {
          if (items.length === 0) {
            return <p className="empty">Ainda não há contas. Crie a primeira pela api, em POST /accounts.</p>
          }
          return (
            <>
              <ul className="card account-list">
                {items.map((account) => (
                  <li key={account.id}>
                    <button type="button" className="account-option" onClick={() => onPick(account)}>
                      <span className="account-who">
                        <strong>{account.holderName}</strong>
                        <span className="muted">CPF {account.maskedDocument}</span>
                      </span>
                      <span className="account-balance">
                        <span className="muted">Saldo</span>
                        <span className="amount">{formatCents(account.balanceCents)}</span>
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
              <LoadMoreAccounts query={accounts} />
            </>
          )
        }}
      </QueryView>
    </div>
  )
}
