import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Account } from '../api'
import { createQueryClient } from '../queries'
import { AccountView } from './AccountView'

const payer: Account = { id: 'payer', holderName: 'Ana Souza', maskedDocument: '***.***.789-**', balanceCents: 1000 }
const payee: Account = { ...payer, id: 'payee', holderName: 'Bruno Lima' }

/** Listas buscadas, como "statement?page=0". */
let lists: string[]

beforeEach(() => {
  lists = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (address: string, init: RequestInit) => {
      const url = new URL(address)
      const list = /(statement|notifications)$/.exec(url.pathname)?.[0]
      const page = Number(url.searchParams.get('page'))
      const size = Number(url.searchParams.get('size'))
      if (list) {
        lists.push(`${list}?page=${page}`)
      }
      // Como na rede: a resposta não chega na mesma tarefa, e uma busca refeita apareceria na contagem
      await new Promise((resolve) => setTimeout(resolve, 20))
      if (init.method === 'POST') {
        return Response.json({ id: 't', status: 'COMPLETED', createdAt: '2027-01-01T12:00:00Z' }, { status: 201 })
      }
      if (list) {
        const item = { id: `${list}-${page}`, amountCents: 100, createdAt: '2027-01-01T12:00:00Z' }
        const extra =
          list === 'statement'
            ? { type: 'DEPOSIT', counterpartyName: null }
            : { type: 'TRANSFER_RECEIVED', transferId: 't', rejectionReason: null }
        return Response.json({ items: [{ ...item, ...extra }], page, size, totalItems: size * 2 })
      }
      return Response.json(
        url.pathname === '/accounts' ? { items: [payer, payee], page, size, totalItems: 2 } : payer,
      )
    }),
  )
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

async function reachConfirmation() {
  render(
    <QueryClientProvider client={createQueryClient()}>
      <AccountView account={payer} onLeave={() => {}} />
    </QueryClientProvider>,
  )
  await userEvent.click(screen.getByRole('button', { name: 'Nova transferência' }))
  await userEvent.selectOptions(await screen.findByLabelText('Conta de destino'), payee.id)
  await userEvent.type(screen.getByLabelText('Valor em reais'), '10')
  await userEvent.click(screen.getByRole('button', { name: 'Continuar' }))
  await screen.findByRole('navigation', { name: 'Páginas do extrato' })
  await screen.findByRole('navigation', { name: 'Páginas das notificações' })
}

async function confirm() {
  await userEvent.click(screen.getByRole('button', { name: 'Confirmar transferência' }))
  await screen.findByRole('heading', { name: 'Transferência concluída' })
}

it('busca cada lista uma vez só depois da transferência', async () => {
  await reachConfirmation()
  lists = []
  await confirm()

  // Espera menor que a consulta rápida das notificações, que começa em 1,5 s
  await new Promise((resolve) => setTimeout(resolve, 300))
  expect(lists.toSorted()).toEqual(['notifications?page=0', 'statement?page=0'])
})

it('volta as listas à primeira página depois da transferência', async () => {
  await reachConfirmation()
  const pagers = ['Páginas do extrato', 'Páginas das notificações']
  for (const name of pagers) {
    await userEvent.click(within(screen.getByRole('navigation', { name })).getByRole('button', { name: 'Próxima' }))
  }
  await waitFor(() => expect(screen.getAllByText('Página 2 de 2')).toHaveLength(2))
  await confirm()

  await waitFor(() => expect(screen.getAllByText('Página 1 de 2')).toHaveLength(2))
})
