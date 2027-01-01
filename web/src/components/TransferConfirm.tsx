import type { Account } from '../api'
import type { Draft } from '../attempts'
import { formatCents } from '../money'
import { FocusHeading } from './FocusHeading'

interface Props {
  payer: Account
  draft: Draft
  sending: boolean
  onConfirm: () => void
  onBack: () => void
}

export function TransferConfirm({ payer, draft, sending, onConfirm, onBack }: Props) {
  return (
    <>
      <FocusHeading level={2}>Confira antes de enviar</FocusHeading>
      <dl className="summary">
        <div className="summary-amount">
          <dt>Valor</dt>
          <dd>{formatCents(draft.amountCents)}</dd>
        </div>
        <div>
          <dt>De</dt>
          <dd>
            {payer.holderName} <span className="muted">CPF {payer.maskedDocument}</span>
          </dd>
        </div>
        <div>
          <dt>Para</dt>
          <dd>
            {draft.payee.holderName} <span className="muted">CPF {draft.payee.maskedDocument}</span>
          </dd>
        </div>
      </dl>
      <div className="actions">
        {/* aria-disabled mantém o foco no botão durante o envio; quem barra o clique é o TransferFlow */}
        <button type="button" className="button button-primary" aria-disabled={sending} onClick={onConfirm}>
          {sending ? 'Enviando…' : 'Confirmar transferência'}
        </button>
        {!sending && (
          <button type="button" className="button button-quiet" onClick={onBack}>
            Alterar os dados
          </button>
        )}
      </div>
      <p className="visually-hidden" role="status">
        {sending && 'Enviando a transferência'}
      </p>
    </>
  )
}
