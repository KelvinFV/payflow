import { useRef, useState } from 'react'
import type { Account, TransferOutcome } from '../api'
import { unsettledDraft, type Draft } from '../attempts'
import { useSendTransfer } from '../queries'
import { TransferConfirm } from './TransferConfirm'
import { TransferForm } from './TransferForm'
import { TransferResult } from './TransferResult'

type Step =
  | { name: 'form'; draft?: Draft }
  | { name: 'confirm'; draft: Draft }
  | { name: 'result'; draft: Draft; outcome: TransferOutcome }

interface Props {
  payer: Account
  /** Chamado a cada resposta, mesmo recusada ou perdida: a tela precisa se atualizar. */
  onAnswer: () => void
  onClose: () => void
}

export function TransferFlow({ payer, onAnswer, onClose }: Props) {
  const [step, setStep] = useState<Step>(() => {
    // Uma transferência que ficou sem resposta é resolvida antes de começar outra
    const draft = unsettledDraft(payer.id)
    return draft ? { name: 'result', draft, outcome: { kind: 'unknown' } } : { name: 'form' }
  })
  const { mutate, isPending } = useSendTransfer()
  // O isPending só muda na próxima renderização; a ref barra o segundo clique na hora
  const sending = useRef(false)

  function send(draft: Draft) {
    if (sending.current) {
      return
    }
    sending.current = true
    setStep({ name: 'confirm', draft })
    mutate(draft, {
      onSuccess: (outcome) => {
        setStep({ name: 'result', draft, outcome })
        onAnswer()
      },
      onSettled: () => {
        sending.current = false
      },
    })
  }

  return (
    <section className="card" aria-label="Transferência">
      {step.name === 'form' && (
        <TransferForm
          payer={payer}
          draft={step.draft}
          onContinue={(draft) => setStep({ name: 'confirm', draft })}
          onCancel={onClose}
        />
      )}
      {step.name === 'confirm' && (
        <TransferConfirm
          payer={payer}
          draft={step.draft}
          sending={isPending}
          onConfirm={() => send(step.draft)}
          onBack={() => setStep({ name: 'form', draft: step.draft })}
        />
      )}
      {step.name === 'result' && (
        <TransferResult
          draft={step.draft}
          outcome={step.outcome}
          onRetry={() => send(step.draft)}
          onEdit={() => setStep({ name: 'form', draft: step.draft })}
          onNew={() => setStep({ name: 'form' })}
          onClose={onClose}
        />
      )}
    </section>
  )
}
