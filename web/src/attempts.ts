import type { Account } from './api'

export interface Draft {
  payerId: string
  payee: Account
  amountCents: number
}

interface Attempt {
  key: string
  draft: Draft
}

/**
 * Última transferência de cada pagador que ainda não teve resposta definitiva. Fica fora do componente
 * para sobreviver a fechar o formulário ou trocar de conta: perder a chave aqui permitiria pagar duas
 * vezes. Some ao recarregar a página, e por isso a tela manda conferir o extrato.
 */
const unsettled = new Map<string, Attempt>()

/** A mesma chave para os mesmos dados; outra se algo mudou ou se a anterior já teve resposta. */
export function keyFor(draft: Draft): string {
  const last = unsettled.get(draft.payerId)
  if (last && last.draft.payee.id === draft.payee.id && last.draft.amountCents === draft.amountCents) {
    return last.key
  }
  const key = crypto.randomUUID()
  unsettled.set(draft.payerId, { key, draft })
  return key
}

export function settle(payerId: string, key: string): void {
  if (unsettled.get(payerId)?.key === key) {
    unsettled.delete(payerId)
  }
}

export function unsettledDraft(payerId: string): Draft | undefined {
  return unsettled.get(payerId)?.draft
}
