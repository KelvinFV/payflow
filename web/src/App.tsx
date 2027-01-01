import { useState } from 'react'
import type { Account } from './api'
import { AccountPicker } from './components/AccountPicker'
import { AccountView } from './components/AccountView'

export function App() {
  const [account, setAccount] = useState<Account | null>(null)
  // Na primeira carga, o foco fica no início da página; depois, acompanha a troca de tela
  const [returning, setReturning] = useState(false)

  return (
    <>
      <header className="topbar">
        <div className="topbar-inner">
          <p className="brand">
            <img src="/favicon.svg" alt="" width="28" height="28" />
            payflow
          </p>
          <p className="simulated">Carteira simulada, sem login e sem dinheiro real</p>
        </div>
      </header>
      <main>
        {account ? (
          <AccountView
            key={account.id}
            account={account}
            onLeave={() => {
              setReturning(true)
              setAccount(null)
            }}
          />
        ) : (
          <AccountPicker focusOnMount={returning} onPick={setAccount} />
        )}
      </main>
    </>
  )
}
