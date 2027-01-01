export interface Account {
  id: string
  holderName: string
  maskedDocument: string
  balanceCents: number
}

export interface StatementItem {
  id: string
  type: 'DEPOSIT' | 'TRANSFER'
  /** Negativo saiu, positivo entrou. */
  amountCents: number
  /** Titular da outra conta; nulo no depósito. */
  counterpartyName: string | null
  createdAt: string
}

export interface NotificationItem {
  id: string
  type: 'TRANSFER_SENT' | 'TRANSFER_RECEIVED' | 'TRANSFER_REJECTED'
  transferId: string
  amountCents: number
  rejectionReason: string | null
  createdAt: string
}

export interface Page<T> {
  items: T[]
  page: number
  size: number
  totalItems: number
}

export interface TransferRequest {
  payerAccountId: string
  payeeAccountId: string
  amountCents: number
}

export interface Transfer extends TransferRequest {
  id: string
  status: string
  createdAt: string
}

/**
 * `unknown` cobre tudo que não prova o que houve com o dinheiro: rede, prazo esgotado, erro 5xx ou
 * resposta que não é da api. Só com `refused` dá para afirmar que nada saiu da conta.
 */
export type TransferOutcome =
  | { kind: 'completed'; transfer: Transfer }
  | { kind: 'refused'; code: string }
  | { kind: 'unknown' }

/** A api respondeu com erro. `code` vem do Problem Details, quando há um. */
export class ApiError extends Error {
  readonly status: number
  readonly code: string | undefined

  constructor(status: number, code?: string) {
    super(`A api respondeu ${status}`)
    this.status = status
    this.code = code
  }
}

/** Não houve resposta: api fora do ar, rede ou prazo esgotado. */
export class NetworkError extends Error {}

const BASE_URL = (import.meta.env.VITE_API_URL || 'http://localhost:8080').replace(/\/+$/, '')
const READ_TIMEOUT_MS = 10_000
const TRANSFER_TIMEOUT_MS = 20_000

async function request<T>(path: string, init: RequestInit): Promise<T> {
  let response: Response
  try {
    response = await fetch(BASE_URL + path, { ...init, credentials: 'omit' })
  } catch (cause) {
    throw new NetworkError('Sem resposta da api', { cause })
  }
  if (!response.ok) {
    throw new ApiError(response.status, await readCode(response))
  }
  try {
    return (await response.json()) as T
  } catch (cause) {
    throw new NetworkError('Resposta incompleta da api', { cause })
  }
}

async function readCode(response: Response): Promise<string | undefined> {
  try {
    const body: unknown = await response.json()
    if (typeof body === 'object' && body !== null && 'code' in body && typeof body.code === 'string') {
      return body.code
    }
  } catch {
    // Corpo vazio ou que não é JSON: fica só o status
  }
  return undefined
}

function get<T>(path: string, signal: AbortSignal): Promise<T> {
  return request<T>(path, { signal: AbortSignal.any([signal, AbortSignal.timeout(READ_TIMEOUT_MS)]) })
}

export function getAccounts(page: number, size: number, signal: AbortSignal) {
  return get<Page<Account>>(`/accounts?page=${page}&size=${size}`, signal)
}

export function getAccount(id: string, signal: AbortSignal) {
  return get<Account>(`/accounts/${id}`, signal)
}

export function getStatement(id: string, page: number, size: number, signal: AbortSignal) {
  return get<Page<StatementItem>>(`/accounts/${id}/statement?page=${page}&size=${size}`, signal)
}

export function getNotifications(id: string, page: number, size: number, signal: AbortSignal) {
  return get<Page<NotificationItem>>(`/accounts/${id}/notifications?page=${page}&size=${size}`, signal)
}

/** Um 2xx sozinho não basta: um proxy no caminho também responde 200, e a chave seria descartada à toa. */
function isCompleted(answer: unknown): answer is Transfer {
  return (
    typeof answer === 'object' &&
    answer !== null &&
    'id' in answer &&
    typeof answer.id === 'string' &&
    'status' in answer &&
    answer.status === 'COMPLETED'
  )
}

export async function sendTransfer(key: string, body: TransferRequest): Promise<TransferOutcome> {
  try {
    const answer = await request<unknown>('/transfers', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(TRANSFER_TIMEOUT_MS),
    })
    return isCompleted(answer) ? { kind: 'completed', transfer: answer } : { kind: 'unknown' }
  } catch (error) {
    if (error instanceof ApiError && error.status < 500 && error.code) {
      return { kind: 'refused', code: error.code }
    }
    return { kind: 'unknown' }
  }
}
