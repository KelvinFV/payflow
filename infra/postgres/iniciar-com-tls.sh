#!/bin/sh
# A montagem do Windows não preserva permissões, e o Postgres recusa uma chave
# legível por outros usuários. Por isso ela é copiada para dentro do contêiner.
set -eu

for arquivo in server.crt server.key; do
  if [ ! -f "/certs/$arquivo" ]; then
    echo "ERRO: falta certs/$arquivo. Rode scripts/gerar-certificados-dev.ps1." >&2
    exit 1
  fi
done

install -d -o postgres -g postgres -m 0700 /etc/payflow-tls
install -o postgres -g postgres -m 0644 /certs/server.crt /etc/payflow-tls/server.crt
install -o postgres -g postgres -m 0600 /certs/server.key /etc/payflow-tls/server.key

exec docker-entrypoint.sh "$@"
