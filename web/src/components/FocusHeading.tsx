import { useEffect, useRef, type ReactNode } from 'react'

interface Props {
  level: 1 | 2
  /** Falso para montar sem puxar o foco. */
  focus?: boolean
  children: ReactNode
}

/** Título que recebe o foco ao aparecer: teclado e leitor de tela seguem para a etapa nova. */
export function FocusHeading({ level, focus = true, children }: Props) {
  const ref = useRef<HTMLHeadingElement>(null)
  useEffect(() => {
    if (focus) {
      ref.current?.focus()
    }
  }, [focus])
  const Tag = level === 1 ? 'h1' : 'h2'
  return (
    <Tag ref={ref} tabIndex={-1}>
      {children}
    </Tag>
  )
}
