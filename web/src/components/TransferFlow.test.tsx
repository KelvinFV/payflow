import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Account, TransferRequest } from '../api'
import { createQueryClient } from '../queries'
import { TransferFlow } from './TransferFlow'

interface Sent {
  key: string | null
  body: TransferRequest
}

let payer: Account
let bruno: Account
let carla: Account
let sent: Sent[]
/** Uma resposta por envio, na ordem. */
let answers: (() => Promise<Response>)[]

const networkFailure = () => Promise.reject(new TypeError('Failed to fetch'))
const json = (status: number, body: unknown) => () => Promise.resolve(Response.json(body, { status }))
const completed = () =>
  json(201, { id: 'transfer-1', status: 'COMPLETED', createdAt: '2027-01-01T12:00:00Z' })()

function newAccount(holderName: string): Account {
  return { id: crypto.randomUUID(), holderName, maskedDocument: '***.***.789-**', balanceCents: 100_000 }
}

beforeEach(() => {
  // Ids novos a cada teste: as chaves pendentes são guardadas por pagador
  payer = newAccount('Ana Souza')
  bruno = newAccount('Bruno Lima')
  carla = newAccount('Carla Mendes')
  sent = []
  answers = []
  vi.stubGlobal(
    'fetch',
    vi.fn((url: string, init: RequestInit) => {
      if (init.method !== 'POST') {
        return json(200, { items: [payer, bruno, carla], page: 0, size: 50, totalItems: 3 })()
      }
      expect(url).toBe('http://localhost:8080/transfers')
      sent.push({
        key: new Headers(init.headers).get('Idempotency-Key'),
        body: JSON.parse(init.body as string) as TransferRequest,
      })
      const answer = answers.shift()
      return answer ? answer() : Promise.reject(new Error('Envio não esperado'))
    }),
  )
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function renderFlow() {
  return render(
    <QueryClientProvider client={createQueryClient()}>
      <TransferFlow payer={payer} onAnswer={() => {}} onClose={() => {}} />
    </QueryClientProvider>,
  )
}

const button = (name: string) => screen.getByRole('button', { name })
const heading = (name: string) => screen.findByRole('heading', { name })

async function fill(payee: Account, amount: string) {
  await userEvent.selectOptions(await screen.findByLabelText('Conta de destino'), payee.id)
  const field = screen.getByLabelText('Valor em reais')
  await userEvent.clear(field)
  await userEvent.type(field, amount)
  await userEvent.click(button('Continuar'))
}

it('pede confirmação antes de enviar e leva o foco a cada etapa', async () => {
  answers = [completed]
  renderFlow()

  await screen.findByLabelText('Conta de destino')
  expect(screen.queryByRole('option', { name: /Ana Souza/ })).toBeNull()
  await fill(bruno, '1.234,56')

  expect(document.activeElement).toBe(await heading('Confira antes de enviar'))
  expect(screen.getByText(/1\.234,56/)).toBeTruthy()
  expect(screen.getByText(/Bruno Lima/)).toBeTruthy()
  expect(sent).toHaveLength(0)

  await userEvent.click(button('Confirmar transferência'))

  expect(document.activeElement).toBe(await heading('Transferência concluída'))
  expect(sent).toHaveLength(1)
  expect(sent[0]?.body).toEqual({ payerAccountId: payer.id, payeeAccountId: bruno.id, amountCents: 123456 })
  expect(sent[0]?.key).toMatch(/^[A-Za-z0-9_-]{1,64}$/)
})

it('não avança com dados inválidos e leva o foco ao campo', async () => {
  renderFlow()
  await fill(bruno, '10.50')

  const field = screen.getByLabelText('Valor em reais')
  expect(document.activeElement).toBe(field)
  expect(field.getAttribute('aria-invalid')).toBe('true')
  expect(screen.getByText(/Use o formato/)).toBeTruthy()
})

it('usa a mesma chave ao tentar de novo depois de uma falha de rede', async () => {
  answers = [networkFailure, json(500, { code: 'INTERNAL_ERROR' }), completed]
  renderFlow()
  await fill(bruno, '10')
  await userEvent.click(button('Confirmar transferência'))

  await heading('Não sabemos se a transferência foi concluída')
  await userEvent.click(button('Tentar de novo'))
  // Um 500 também não prova que o dinheiro ficou parado
  await waitFor(() => expect(sent).toHaveLength(2))
  await heading('Não sabemos se a transferência foi concluída')
  await userEvent.click(button('Tentar de novo'))

  await heading('Transferência concluída')
  expect(sent).toHaveLength(3)
  expect(new Set(sent.map(({ key }) => key)).size).toBe(1)
  expect(sent[2]?.body).toEqual(sent[0]?.body)
})

it('não dá por concluída uma resposta 200 que não é a da transferência, e mantém a chave', async () => {
  answers = [json(200, {}), completed]
  renderFlow()
  await fill(bruno, '10')
  await userEvent.click(button('Confirmar transferência'))

  await heading('Não sabemos se a transferência foi concluída')
  await userEvent.click(button('Tentar de novo'))

  await heading('Transferência concluída')
  expect(sent[1]?.key).toBe(sent[0]?.key)
})

it('guarda a chave se o formulário for fechado sem resposta', async () => {
  answers = [networkFailure, completed]
  const first = renderFlow()
  await fill(bruno, '10')
  await userEvent.click(button('Confirmar transferência'))
  await heading('Não sabemos se a transferência foi concluída')
  first.unmount()

  renderFlow()
  await heading('Não sabemos se a transferência foi concluída')
  await userEvent.click(button('Tentar de novo'))

  await heading('Transferência concluída')
  expect(sent[1]?.key).toBe(sent[0]?.key)
})

it.each([
  ['o valor', () => fill(bruno, '20')],
  ['a conta de destino', () => fill(carla, '10')],
])('usa outra chave ao mudar %s', async (_, change) => {
  answers = [networkFailure, completed]
  renderFlow()
  await fill(bruno, '10')
  await userEvent.click(button('Confirmar transferência'))
  await heading('Não sabemos se a transferência foi concluída')

  await userEvent.click(button('Alterar os dados'))
  await change()
  await userEvent.click(button('Confirmar transferência'))

  await heading('Transferência concluída')
  expect(sent).toHaveLength(2)
  expect(sent[1]?.key).not.toBe(sent[0]?.key)
})

it('explica a recusa pelo code e usa outra chave no pedido seguinte, mesmo com dados iguais', async () => {
  answers = [json(422, { code: 'INSUFFICIENT_BALANCE', detail: 'texto da api' }), completed]
  renderFlow()
  await fill(bruno, '10')
  await userEvent.click(button('Confirmar transferência'))

  await heading('Transferência recusada')
  expect(screen.getByText(/saldo da conta não cobre/)).toBeTruthy()

  await userEvent.click(button('Alterar os dados'))
  await userEvent.click(await screen.findByRole('button', { name: 'Continuar' }))
  await userEvent.click(button('Confirmar transferência'))

  await heading('Transferência concluída')
  expect(sent[1]?.key).not.toBe(sent[0]?.key)
})

it('envia um pedido só com clique duplo', async () => {
  let respond: (response: Response) => void = () => {}
  answers = [() => new Promise((resolve) => (respond = resolve)), completed]
  renderFlow()
  await fill(bruno, '10')

  const confirm = button('Confirmar transferência')
  // Dois cliques na mesma tarefa, antes de qualquer nova renderização, e mais um durante o envio
  confirm.click()
  confirm.click()
  await userEvent.click(await screen.findByRole('button', { name: 'Enviando…' }))
  respond(await completed())

  await heading('Transferência concluída')
  expect(sent).toHaveLength(1)
})
