const brl = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' })

/** Teto do contrato da api (`amountCents`). Não é o limite por transferência, que só a api conhece. */
const MAX_CENTS = 100_000_000_000

type ParsedAmount = { ok: true; cents: number } | { ok: false; message: string }

/** O expoente vai no texto (123E-2): o Intl o lê como decimal exato, sem dividir por 100 em ponto flutuante. */
export function formatCents(cents: number): string {
  return brl.format(`${cents}E-2` as `${number}`)
}

/** Para o extrato: o sinal aparece também na entrada, para não depender só da cor. */
export function formatSignedCents(cents: number): string {
  return `${cents < 0 ? '−' : '+'} ${formatCents(Math.abs(cents))}`
}

/** Lê "1.234,56" para 123456, só com texto e inteiros. */
export function parseAmount(text: string): ParsedAmount {
  const clean = text.replace(/^\s*R\$/, '').trim()
  if (clean === '') {
    return { ok: false, message: 'Informe o valor.' }
  }
  // O ponto só vale separando milhares: "10.50" é recusado em vez de virar outro valor
  const match = /^(\d+|[1-9]\d{0,2}(?:\.\d{3})+)(?:,(\d{1,2}))?$/.exec(clean)
  if (!match) {
    return { ok: false, message: 'Use o formato 1.234,56, com vírgula antes dos centavos.' }
  }
  const reais = (match[1] ?? '').replaceAll('.', '').replace(/^0+/, '')
  const centavos = (match[2] ?? '').padEnd(2, '0')
  // Até 12 dígitos de reais, o inteiro cabe com folga em Number.MAX_SAFE_INTEGER
  const cents = reais.length > 12 ? Infinity : Number(reais + centavos)
  if (cents > MAX_CENTS) {
    return { ok: false, message: 'O valor é alto demais.' }
  }
  if (cents === 0) {
    return { ok: false, message: 'O valor precisa ser maior que zero.' }
  }
  return { ok: true, cents }
}
