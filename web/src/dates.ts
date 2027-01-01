const dateTime = new Intl.DateTimeFormat('pt-BR', {
  dateStyle: 'short',
  timeStyle: 'short',
  timeZone: 'America/Sao_Paulo',
})

/** Recebe o instante em UTC da api e mostra no horário de São Paulo. */
export function formatDateTime(iso: string): string {
  return dateTime.format(new Date(iso))
}
