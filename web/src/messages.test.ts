import { expect, it } from 'vitest'
import { ApiError, NetworkError, type NotificationItem } from './api'
import { formatDateTime } from './dates'
import { messageForError, notificationText } from './messages'

it.each([
  ['INSUFFICIENT_BALANCE', /saldo/],
  ['TRANSFER_LIMIT_EXCEEDED', /limite por transferência/],
  ['DAILY_LIMIT_EXCEEDED', /limite diário/],
  ['ACCOUNT_NOT_FOUND', /não foi encontrada/],
  ['SAME_ACCOUNT', /diferente da conta de origem/],
  ['IDEMPOTENCY_KEY_REUSED', /outros dados/],
  ['INVALID_REQUEST', /não aceitou os dados/],
])('escolhe a mensagem de %s', (code, expected) => {
  expect(messageForError(new ApiError(422, code))).toMatch(expected)
})

it('usa a mensagem genérica para código desconhecido, ausente ou igual a nome de Object.prototype', () => {
  const generic = messageForError(new ApiError(500, 'INTERNAL_ERROR'))
  expect(generic).toMatch(/Algo deu errado/)
  expect(messageForError(new ApiError(502))).toBe(generic)
  expect(messageForError(new ApiError(400, 'constructor'))).toBe(generic)
})

it('diz que não conseguiu falar com a api quando não há resposta', () => {
  expect(messageForError(new NetworkError())).toMatch(/Não conseguimos falar com o payflow/)
})

it('explica o motivo na notificação recusada', () => {
  const item: NotificationItem = {
    id: '1',
    type: 'TRANSFER_REJECTED',
    transferId: '2',
    amountCents: 1000,
    rejectionReason: 'DAILY_LIMIT_EXCEEDED',
    createdAt: '2027-01-01T00:00:00Z',
  }
  expect(notificationText(item).detail).toMatch(/limite diário atingido/)
})

it('mostra a data no horário de São Paulo', () => {
  expect(formatDateTime('2027-01-01T01:30:00Z')).toBe('31/12/2026, 22:30')
})
