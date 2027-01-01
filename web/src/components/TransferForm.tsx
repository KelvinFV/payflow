import { useRef, useState, type FormEvent } from 'react'
import type { Account } from '../api'
import type { Draft } from '../attempts'
import { formatCents, parseAmount } from '../money'
import { useAccounts } from '../queries'
import { FocusHeading } from './FocusHeading'
import { LoadMoreAccounts } from './LoadMoreAccounts'
import { QueryView } from './QueryView'

/** Aqui só importam nome e documento, que quase não mudam: reabrir o formulário não busca tudo de novo. */
const PAYEES_STALE_MS = 60_000

interface Props {
  payer: Account
  /** Dados já preenchidos, quando a pessoa volta para alterar. */
  draft: Draft | undefined
  onContinue: (draft: Draft) => void
  onCancel: () => void
}

export function TransferForm({ payer, draft, onContinue, onCancel }: Props) {
  const accounts = useAccounts(PAYEES_STALE_MS)
  const [payeeId, setPayeeId] = useState(draft?.payee.id ?? '')
  const [amount, setAmount] = useState(draft ? formatCents(draft.amountCents).replace(/^R\$\s*/, '') : '')
  const [errors, setErrors] = useState<{ payee?: string; amount?: string }>({})
  const payeeField = useRef<HTMLSelectElement>(null)
  const amountField = useRef<HTMLInputElement>(null)

  const payees = (accounts.data?.items ?? []).filter(({ id }) => id !== payer.id)

  function submit(event: FormEvent) {
    event.preventDefault()
    const payee = payees.find(({ id }) => id === payeeId)
    const parsed = parseAmount(amount)
    if (payee && parsed.ok) {
      onContinue({ payerId: payer.id, payee, amountCents: parsed.cents })
      return
    }
    setErrors({
      payee: payee ? undefined : 'Escolha a conta de destino.',
      amount: parsed.ok ? undefined : parsed.message,
    })
    const firstInvalid = payee ? amountField : payeeField
    firstInvalid.current?.focus()
  }

  return (
    <>
      <FocusHeading level={2}>Nova transferência</FocusHeading>
      <QueryView query={accounts} loading="Carregando as contas de destino…">
        {() =>
          payees.length === 0 && !accounts.hasNextPage ? (
            <p className="empty">Não há outra conta para receber.</p>
          ) : (
            <form id="transfer-form" noValidate onSubmit={submit}>
              <div className="field">
                <label htmlFor="payee">Conta de destino</label>
                <select
                  ref={payeeField}
                  id="payee"
                  value={payeeId}
                  aria-invalid={errors.payee !== undefined}
                  aria-describedby={errors.payee ? 'payee-error' : undefined}
                  onChange={(event) => setPayeeId(event.target.value)}
                >
                  <option value="">Escolha uma conta</option>
                  {payees.map((account) => (
                    <option key={account.id} value={account.id}>
                      {account.holderName} · CPF {account.maskedDocument}
                    </option>
                  ))}
                </select>
                {errors.payee && (
                  <p id="payee-error" className="field-error">
                    {errors.payee}
                  </p>
                )}
                <LoadMoreAccounts query={accounts} />
              </div>
              <div className="field">
                <label htmlFor="amount">Valor em reais</label>
                <input
                  ref={amountField}
                  id="amount"
                  type="text"
                  inputMode="decimal"
                  autoComplete="off"
                  placeholder="0,00"
                  value={amount}
                  aria-invalid={errors.amount !== undefined}
                  aria-describedby={errors.amount ? 'amount-error amount-hint' : 'amount-hint'}
                  onChange={(event) => setAmount(event.target.value)}
                />
                {errors.amount && (
                  <p id="amount-error" className="field-error">
                    {errors.amount}
                  </p>
                )}
                <p id="amount-hint" className="muted">
                  Exemplo: 1.234,56
                </p>
              </div>
            </form>
          )
        }
      </QueryView>
      <div className="actions">
        {payees.length > 0 && (
          <button type="submit" form="transfer-form" className="button button-primary">
            Continuar
          </button>
        )}
        <button type="button" className="button button-quiet" onClick={onCancel}>
          Cancelar
        </button>
      </div>
    </>
  )
}
