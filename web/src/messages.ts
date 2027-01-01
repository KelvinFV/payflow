import { ApiError, NetworkError, type NotificationItem, type StatementItem } from './api'
import { formatCents } from './money'

const GENERIC = 'Algo deu errado do nosso lado. Tente de novo em instantes.'

const BY_CODE = new Map([
  ['INSUFFICIENT_BALANCE', 'O saldo da conta não cobre este valor.'],
  ['TRANSFER_LIMIT_EXCEEDED', 'O valor passa do limite por transferência. Tente um valor menor.'],
  [
    'DAILY_LIMIT_EXCEEDED',
    'Com este valor, a conta passa do limite diário de transferências. Tente um valor menor ou espere até amanhã.',
  ],
  ['ACCOUNT_NOT_FOUND', 'A conta não foi encontrada. Atualize a página e escolha de novo.'],
  ['SAME_ACCOUNT', 'A conta de destino precisa ser diferente da conta de origem.'],
  ['IDEMPOTENCY_KEY_REUSED', 'Este pedido já tinha sido usado com outros dados. Revise a transferência e confirme de novo.'],
  ['INVALID_REQUEST', 'O payflow não aceitou os dados enviados. Revise e tente de novo.'],
])

const REJECTION_REASONS = new Map([
  ['INSUFFICIENT_BALANCE', 'saldo insuficiente'],
  ['TRANSFER_LIMIT_EXCEEDED', 'valor acima do limite por transferência'],
  ['DAILY_LIMIT_EXCEEDED', 'limite diário atingido'],
])

export function messageForCode(code: string | undefined): string {
  return BY_CODE.get(code ?? '') ?? GENERIC
}

export function messageForError(error: unknown): string {
  if (error instanceof NetworkError) {
    return 'Não conseguimos falar com o payflow. Confira se a api está no ar e tente de novo.'
  }
  return messageForCode(error instanceof ApiError ? error.code : undefined)
}

/** Só estes três códigos deixam a transferência registrada como recusada. */
export function isRejection(code: string): boolean {
  return REJECTION_REASONS.has(code)
}

export function statementTitle(item: StatementItem): string {
  if (item.type === 'DEPOSIT') {
    return 'Depósito'
  }
  return item.amountCents < 0 ? 'Transferência enviada' : 'Transferência recebida'
}

export function notificationText(item: NotificationItem): { title: string; detail: string } {
  const amount = formatCents(item.amountCents)
  switch (item.type) {
    case 'TRANSFER_SENT':
      return { title: 'Transferência enviada', detail: `Você enviou ${amount}.` }
    case 'TRANSFER_RECEIVED':
      return { title: 'Transferência recebida', detail: `Você recebeu ${amount}.` }
    case 'TRANSFER_REJECTED': {
      const reason = REJECTION_REASONS.get(item.rejectionReason ?? '') ?? 'motivo não informado'
      return { title: 'Transferência recusada', detail: `${amount} não saiu da conta: ${reason}.` }
    }
  }
}
