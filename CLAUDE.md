# payflow

Carteira digital simulada, para portfólio: contas, transferências, extrato e notificações por eventos.
Estas regras valem para o orquestrador e para todos os subagentes.

## Commits
- Quem faz commit é a pessoa dona do repositório. Nunca rode `git commit`, `git push`, `git tag` nem crie repositório ou branch remota.
- Os únicos comandos git permitidos são `git status` e `git diff`.
- No fim de cada etapa, o orquestrador entrega um bloco para o PowerShell com `git add` arquivo por arquivo (nunca `git add .` nem `-A`) e `git commit -m` em Conventional Commits, em português.

## Código
- Idioma: português do Brasil em comentários, mensagens e documentação; inglês em classes, variáveis, tabelas e endpoints.
- Dinheiro sempre em centavos: `long` no Java, `BIGINT` no banco. Nunca `double` nem `float`.
- Erros da api em Problem Details (RFC 9457).
- O documento do titular nunca aparece inteiro em resposta, log, mensagem de erro ou `toString`.
- Chaves e senhas só por variável de ambiente. Nenhum segredo real no repositório.
- Escopo pequeno: se algo não couber, avise em vez de acrescentar.

## Quem mexe onde

| Agente | Pastas |
|---|---|
| backend-java | `api/src/main`, `api/pom.xml` e o Maven Wrapper (`api/mvnw`, `api/mvnw.cmd`, `api/.mvn`) |
| test-engineer | `api/src/test` |
| frontend-react | `web`, menos `web/Dockerfile` e a configuração do nginx |
| infra-ci | raiz (menos `README.md` e `CLAUDE.md`), `scripts`, `.github`, `api/Dockerfile`, `web/Dockerfile` e a configuração do nginx |
| money-reviewer, security-reviewer | só leitura |
| orquestrador | `README.md`, `CLAUDE.md`, `docs`, `.claude` |

Cada subagente só mexe nas próprias pastas. Dois agentes nunca editam o mesmo arquivo ao mesmo tempo.

## Testes
- api: `./mvnw verify` (precisa do Docker rodando). Só o test-engineer e o orquestrador rodam a suíte completa, um de cada vez.
- web: `npm run lint` e `npm test`.

## Disco
Há pouco espaço no C:. Avise antes de baixar imagem grande ou instalar qualquer coisa.
