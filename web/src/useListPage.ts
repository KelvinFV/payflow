import { useState } from 'react'

/** Página atual de uma lista da conta. Depois de uma transferência, volta à primeira, onde está a novidade. */
export function useListPage(transferredAt: number) {
  const [page, setPage] = useState(0)
  const [seen, setSeen] = useState(transferredAt)
  // Ajuste durante a renderização, e não key: remontar a lista cancelaria e refaria a busca em andamento
  if (seen !== transferredAt) {
    setSeen(transferredAt)
    setPage(0)
  }
  return [page, setPage] as const
}
