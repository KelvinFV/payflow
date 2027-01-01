import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import type { StatementItem } from '../api'
import { createQueryClient } from '../queries'
import { Statement } from './Statement'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

it('mostra para quem foi e de quem veio a transferência, e nada no depósito', async () => {
  const createdAt = '2027-01-01T12:00:00Z'
  const items: StatementItem[] = [
    { id: '1', type: 'TRANSFER', amountCents: -1000, counterpartyName: 'Bruno Lima', createdAt },
    { id: '2', type: 'TRANSFER', amountCents: 2000, counterpartyName: 'Ana Souza', createdAt },
    { id: '3', type: 'DEPOSIT', amountCents: 3000, counterpartyName: null, createdAt },
  ]
  vi.stubGlobal('fetch', () => Promise.resolve(Response.json({ items, page: 0, size: 10, totalItems: 3 })))
  render(
    <QueryClientProvider client={createQueryClient()}>
      <Statement accountId="conta" transferredAt={0} />
    </QueryClientProvider>,
  )

  const rows = (await screen.findAllByRole('listitem')).map((row) => row.textContent)
  expect(rows[0]).toContain('Transferência enviadaPara Bruno Lima')
  expect(rows[1]).toContain('Transferência recebidaDe Ana Souza')
  expect(rows[2]).toContain('Depósito01/01/2027')
})
