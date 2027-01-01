import type { TransferOutcome } from '../api'
import type { Draft } from '../attempts'
import { formatDateTime } from '../dates'
import { isRejection, messageForCode } from '../messages'
import { formatCents } from '../money'
import { FocusHeading } from './FocusHeading'

interface Props {
  draft: Draft
  outcome: TransferOutcome
  onRetry: () => void
  onEdit: () => void
  onNew: () => void
  onClose: () => void
}

export function TransferResult({ draft, outcome, onRetry, onEdit, onNew, onClose }: Props) {
  const what = `${formatCents(draft.amountCents)} para ${draft.payee.holderName}`
  const close = (
    <button type="button" className="button button-quiet" onClick={onClose}>
      Fechar
    </button>
  )

  if (outcome.kind === 'completed') {
    return (
      <div className="result result-ok">
        <FocusHeading level={2}>Transferência concluída</FocusHeading>
        <p className="result-what">{what}</p>
        <p className="muted">
          Em {formatDateTime(outcome.transfer.createdAt)}. Identificador: {outcome.transfer.id}
        </p>
        <div className="actions">
          <button type="button" className="button button-primary" onClick={onNew}>
            Fazer outra
          </button>
          {close}
        </div>
      </div>
    )
  }

  if (outcome.kind === 'refused') {
    return (
      <div className="result result-refused">
        <FocusHeading level={2}>
          {isRejection(outcome.code) ? 'Transferência recusada' : 'Transferência não realizada'}
        </FocusHeading>
        <p className="result-what">{what}</p>
        <p>{messageForCode(outcome.code)} Nenhum dinheiro saiu da conta.</p>
        <div className="actions">
          <button type="button" className="button button-primary" onClick={onEdit}>
            Alterar os dados
          </button>
          {close}
        </div>
      </div>
    )
  }

  return (
    <div className="result result-unknown">
      <FocusHeading level={2}>Não sabemos se a transferência foi concluída</FocusHeading>
      <p className="result-what">{what}</p>
      <p>
        A confirmação do payflow não chegou. Tentar de novo é seguro: o pedido é o mesmo, e o dinheiro não sai duas
        vezes.
      </p>
      <p>Se preferir mudar os dados ou recarregar a página, confira antes no extrato se ela já aparece.</p>
      <div className="actions">
        <button type="button" className="button button-primary" onClick={onRetry}>
          Tentar de novo
        </button>
        <button type="button" className="button button-quiet" onClick={onEdit}>
          Alterar os dados
        </button>
        {close}
      </div>
    </div>
  )
}
