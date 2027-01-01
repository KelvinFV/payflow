import { describe, expect, it } from 'vitest'
import { formatCents, formatSignedCents, parseAmount } from './money'

// O Intl separa "R$" do número com espaço não separável
const plain = (text: string) => text.replaceAll('\u00a0', ' ')

describe('parseAmount', () => {
  it.each([
    ['1.234,56', 123456],
    ['1234,56', 123456],
    ['1.234', 123400],
    ['10', 1000],
    ['10,5', 1050],
    ['0,01', 1],
    ['007,10', 710],
    [' R$ 19,99 ', 1999],
    // Em ponto flutuante, 1.15 * 100 dá 114,99999999999999
    ['1,15', 115],
    ['1.000.000.000,00', 100_000_000_000],
  ])('lê %j como %i centavos', (text, cents) => {
    expect(parseAmount(text)).toEqual({ ok: true, cents })
  })

  it.each([
    '', '   ', '0', '0,00', '-5', '10.50', '1,234.56', '1.23,45', '0.123', '12.34.567', '10,123', '10,', ',50',
    '1e3', 'abc', '1 000', '1.000.000.000,01', '99999999999999999999',
  ])('recusa %j', (text) => {
    expect(parseAmount(text).ok).toBe(false)
  })
})

describe('formatação', () => {
  it.each([
    [0, 'R$ 0,00'],
    [5, 'R$ 0,05'],
    [123456, 'R$ 1.234,56'],
    [-5, '-R$ 0,05'],
    [Number.MAX_SAFE_INTEGER, 'R$ 90.071.992.547.409,91'],
  ])('mostra %i centavos como %s', (cents, text) => {
    expect(plain(formatCents(cents))).toBe(text)
  })

  it('mostra o sinal da entrada e da saída', () => {
    expect(plain(formatSignedCents(1000))).toBe('+ R$ 10,00')
    expect(plain(formatSignedCents(-1000))).toBe('− R$ 10,00')
  })
})
