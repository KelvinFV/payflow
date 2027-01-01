import {
  keepPreviousData,
  QueryClient,
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
  type InfiniteData,
  type Query,
} from '@tanstack/react-query'
import { ApiError, getAccount, getAccounts, getNotifications, getStatement, sendTransfer, type Account, type Page } from './api'
import { keyFor, settle, type Draft } from './attempts'

const ACCOUNTS_PAGE = 50
const STATEMENT_PAGE = 10
const NOTIFICATIONS_PAGE = 5

const POLL_MS = 15_000
const FAST_POLL_MS = 1_500
/** Folga para o caminho outbox, Kafka e consumidor depois de uma transferência. */
const FAST_POLL_WINDOW_MS = 15_000

export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        // "always": sem rede, o padrão deixaria a tela carregando para sempre, em vez de mostrar o erro
        networkMode: 'always',
        retry: (failures, error) => failures < 1 && !(error instanceof ApiError && error.status < 500),
      },
      // Nunca repete sozinha: quem decide tentar de novo é a pessoa
      mutations: { networkMode: 'always', retry: false },
    },
  })
}

/** Sem dados na tela, quem tenta de novo é a pessoa. Com a aba escondida, o TanStack Query já pausa. */
function poll(query: Pick<Query, 'state'>): number | false {
  return query.state.data === undefined ? false : POLL_MS
}

function joinPages({ pages }: InfiniteData<Page<Account>>) {
  return {
    items: pages.flatMap((page) => page.items),
    total: pages.at(-1)?.totalItems ?? 0,
    pageCount: pages.length,
  }
}

/** `staleTime`: por quanto tempo aproveitar as contas já carregadas; com 0, o saldo é sempre buscado de novo. */
export function useAccounts(staleTime = 0) {
  return useInfiniteQuery({
    queryKey: ['accounts'],
    queryFn: ({ pageParam, signal }) => getAccounts(pageParam, ACCOUNTS_PAGE, signal),
    initialPageParam: 0,
    getNextPageParam: (last) => ((last.page + 1) * last.size < last.totalItems ? last.page + 1 : undefined),
    select: joinPages,
    staleTime,
  })
}

export function useAccount(account: Account) {
  return useQuery({
    queryKey: ['account', account.id],
    queryFn: ({ signal }) => getAccount(account.id, signal),
    initialData: account,
    refetchInterval: poll,
  })
}

export function useStatement(accountId: string, page: number) {
  return useQuery({
    queryKey: ['account', accountId, 'statement', page],
    queryFn: ({ signal }) => getStatement(accountId, page, STATEMENT_PAGE, signal),
    placeholderData: keepPreviousData,
    refetchInterval: poll,
  })
}

/** `transferredAt`: quando a última transferência desta tela teve resposta; 0 se não houve. */
export function useNotifications(accountId: string, page: number, transferredAt: number) {
  return useQuery({
    queryKey: ['account', accountId, 'notifications', page],
    queryFn: ({ signal }) => getNotifications(accountId, page, NOTIFICATIONS_PAGE, signal),
    placeholderData: keepPreviousData,
    refetchInterval: (query) =>
      Date.now() - transferredAt < FAST_POLL_WINDOW_MS && query.state.data ? FAST_POLL_MS : poll(query),
  })
}

export function useSendTransfer() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async (draft: Draft) => {
      const key = keyFor(draft)
      const outcome = await sendTransfer(key, {
        payerAccountId: draft.payerId,
        payeeAccountId: draft.payee.id,
        amountCents: draft.amountCents,
      })
      if (outcome.kind !== 'unknown') {
        settle(draft.payerId, key)
      }
      return outcome
    },
    // Aqui, e não na tela, para valer mesmo se a pessoa trocar de conta durante o envio
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: ['accounts'] })
      void queryClient.invalidateQueries({ queryKey: ['account'] })
    },
  })
}
