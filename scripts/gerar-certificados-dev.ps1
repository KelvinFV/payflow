<#
.SYNOPSIS
Gera o certificado TLS autoassinado do Postgres, só para desenvolvimento.

.PARAMETER Force
Substitui o certificado existente.

.EXAMPLE
powershell -ExecutionPolicy Bypass -File scripts\gerar-certificados-dev.ps1
#>
[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = 'Stop'

function Find-OpenSsl {
    $candidates = @()
    foreach ($base in @($env:ProgramFiles, ${env:ProgramFiles(x86)}, "$env:LOCALAPPDATA\Programs")) {
        if ($base) {
            $candidates += "$base\Git\mingw64\bin\openssl.exe"
            $candidates += "$base\Git\usr\bin\openssl.exe"
        }
    }
    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    $command = Get-Command openssl.exe -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($command) { return $command.Path }
    throw 'openssl.exe não encontrado. Instale o Git para Windows ou coloque o openssl no PATH.'
}

$certsDir = Join-Path (Split-Path -Parent $PSScriptRoot) 'certs'
$crt = Join-Path $certsDir 'server.crt'
$key = Join-Path $certsDir 'server.key'

if (-not $Force -and ((Test-Path -LiteralPath $crt) -or (Test-Path -LiteralPath $key))) {
    throw "Já existe certificado em $certsDir. Use -Force para substituir."
}

$openssl = Find-OpenSsl
New-Item -ItemType Directory -Path $certsDir -Force | Out-Null

$config = Join-Path $certsDir 'openssl.tmp.cnf'
$crtTmp = "$crt.tmp"
$keyTmp = "$key.tmp"

try {
    # Configuração própria: o resultado não depende do openssl.cnf instalado.
    Set-Content -LiteralPath $config -Encoding Ascii -Value @'
[req]
prompt = no
distinguished_name = dn
x509_extensions = ext
[dn]
CN = payflow-dev-db
[ext]
basicConstraints = critical,CA:FALSE
keyUsage = critical,digitalSignature,keyEncipherment
extendedKeyUsage = serverAuth
subjectAltName = DNS:db,DNS:localhost,IP:127.0.0.1
'@

    # O openssl escreve o progresso no stderr, e com 'Stop' o PowerShell 5.1
    # trataria isso como erro. Quem decide é o código de saída.
    $ErrorActionPreference = 'Continue'
    $output = & $openssl req -x509 -newkey rsa:2048 -sha256 -nodes -days 825 `
        -config $config -keyout $keyTmp -out $crtTmp 2>&1
    $exitCode = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'

    if ($exitCode -ne 0) {
        throw "O openssl falhou (código $exitCode): $($output | Out-String)"
    }

    # Só troca os arquivos depois de gerar os dois com sucesso.
    Move-Item -LiteralPath $keyTmp -Destination $key -Force
    Move-Item -LiteralPath $crtTmp -Destination $crt -Force
}
finally {
    Remove-Item -LiteralPath $config, $keyTmp, $crtTmp -Force -ErrorAction SilentlyContinue
}

Write-Host "Certificado de desenvolvimento gerado em $certsDir (válido por 825 dias)."
Write-Host 'Se o banco já estiver rodando: docker compose up -d --force-recreate db'
