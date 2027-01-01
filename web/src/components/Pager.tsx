interface Props {
  label: string
  page: number
  size: number
  totalItems: number
  onChange: (page: number) => void
}

export function Pager({ label, page, size, totalItems, onChange }: Props) {
  const pages = Math.ceil(totalItems / size)
  if (pages <= 1) {
    return null
  }
  const isFirst = page === 0
  const isLast = page >= pages - 1
  // aria-disabled, e não disabled, para o botão não perder o foco ao chegar na ponta
  return (
    <nav className="pager" aria-label={label}>
      <button
        type="button"
        className="button button-quiet"
        aria-disabled={isFirst}
        onClick={() => !isFirst && onChange(page - 1)}
      >
        Anterior
      </button>
      <span role="status">
        Página {page + 1} de {pages}
      </span>
      <button
        type="button"
        className="button button-quiet"
        aria-disabled={isLast}
        onClick={() => !isLast && onChange(page + 1)}
      >
        Próxima
      </button>
    </nav>
  )
}
