---
name: bloco-commit
description: Monta o bloco de commits para colar no PowerShell, com git add arquivo por arquivo e mensagens em Conventional Commits em português.
disable-model-invocation: true
allowed-tools: Bash(git status *), Bash(git diff *)
---

# Montar o bloco de commits

1. Rode `git status --porcelain --untracked-files=all` e `git diff`. Arquivos novos não aparecem no `git diff`: leia o conteúdo deles.
2. Confira que nenhum arquivo traz segredo nem deveria estar fora do Git (`.env`, `certs/`, `target/`, `node_modules/`). Se houver, avise e deixe fora do bloco.
3. Agrupe os arquivos em commits pequenos e coerentes, na ordem em que fazem sentido. Cada arquivo entra em um commit só.
4. Escreva um único bloco `powershell`:
   - um `git add` por arquivo, com o caminho entre aspas; nunca `git add .`, `-A` nem pasta inteira;
   - `git commit -m "tipo(escopo): descrição"` em português, no presente. Exemplo: `feat(transferencias): aplica a chave de idempotência`;
   - sem `&&`, que não existe no PowerShell 5.1.
5. Confira que todos os arquivos do `git status` estão no bloco ou foram citados como deixados de fora.

Nunca rode `git add`, `git commit` nem `git push`. Só mostre o bloco.
