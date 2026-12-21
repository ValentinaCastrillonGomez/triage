<#
.SYNOPSIS
  Despliega VidaCruz en Azure Container Apps.

.DESCRIPTION
  1. Crea el resource group y el ACR (Basic) si no existen.
  2. Importa Kafka y Redis al ACR (evita los límites de descarga de Docker Hub).
  3. Construye y sube ms-triage y ms-asistente con podman (o docker).
  4. Despliega main.bicep.

  Secretos:
  - GEMINI_API_KEY se lee de la variable de entorno o del .env de la raíz (nunca se imprime).
  - La contraseña de BD, la de Redis y las API keys se generan la primera vez y se guardan en
    deploy/azure/.secretos.local.json (ignorado por git). Las siguientes ejecuciones los reutilizan.

.EXAMPLE
  ./deploy/azure/desplegar.ps1
  ./deploy/azure/desplegar.ps1 -SlaFactor 0.1 -SinConstruir
#>
param(
    [string]$ResourceGroup = 'rg-vidacruz',
    [string]$Location = 'centralus',
    [string]$ImageTag,
    [string]$SlaFactor = '1.0',
    [string]$Contenedores = 'podman',
    [switch]$SinConstruir
)

$ErrorActionPreference = 'Stop'
$raiz = Resolve-Path (Join-Path $PSScriptRoot '../..')

function Invoke-Az {
    $salida = & az @args
    if ($LASTEXITCODE -ne 0) { throw "Falló: az $($args -join ' ')" }
    $salida
}

function New-Secreto([int]$largo = 32) {
    $bytes = New-Object byte[] $largo
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    ([Convert]::ToBase64String($bytes) -replace '[+/=]', '').Substring(0, $largo - 8)
}

function Get-VariableDeEntorno([string]$nombre) {
    $valor = [Environment]::GetEnvironmentVariable($nombre)
    if (-not $valor -and (Test-Path "$raiz/.env")) {
        $linea = Get-Content "$raiz/.env" | Where-Object { $_ -match "^\s*$nombre\s*=" } | Select-Object -First 1
        if ($linea) { $valor = ($linea -split '=', 2)[1].Trim() }
    }
    $valor
}

# --- Secretos ---
$gemini = Get-VariableDeEntorno 'GEMINI_API_KEY'
if (-not $gemini) { throw 'Falta GEMINI_API_KEY (variable de entorno o .env)' }

$archivoSecretos = Join-Path $PSScriptRoot '.secretos.local.json'
if (Test-Path $archivoSecretos) {
    $s = Get-Content $archivoSecretos -Raw | ConvertFrom-Json
} else {
    $s = [pscustomobject]@{
        dbPassword     = 'Vc1-' + (New-Secreto)
        redisPassword  = New-Secreto
        keyEnfermeria  = 'enf-' + (New-Secreto)
        keyMedico      = 'med-' + (New-Secreto)
        keyAdmin       = 'adm-' + (New-Secreto)
    }
    $s | ConvertTo-Json | Set-Content -Encoding utf8 $archivoSecretos
    Write-Host "Secretos generados en $archivoSecretos (no se commitea)"
}
$apiKeys = "$($s.keyEnfermeria):ENFERMERIA,$($s.keyMedico):MEDICO,$($s.keyAdmin):ADMIN"

# --- Resource group y ACR ---
$sub = Invoke-Az account show --query id -o tsv
$acr = 'acrvidacruz' + ($sub -replace '-', '').Substring(0, 6)
Invoke-Az group create -n $ResourceGroup -l $Location --tags proyecto=vidacruz-triaje -o none
if (-not (az acr show -n $acr --query name -o tsv 2>$null)) {
    Invoke-Az acr create -g $ResourceGroup -n $acr --sku Basic -l $Location -o none
}
$servidor = "$acr.azurecr.io"

$infra = Invoke-Az acr repository list -n $acr -o tsv
if ($infra -notcontains 'infra/kafka') { Invoke-Az acr import -n $acr --source docker.io/apache/kafka:3.9.1 --image infra/kafka:3.9.1 -o none }
if ($infra -notcontains 'infra/redis') { Invoke-Az acr import -n $acr --source docker.io/library/redis:7-alpine --image infra/redis:7-alpine -o none }

# --- Imágenes ---
if (-not $ImageTag) { $ImageTag = (git -C $raiz rev-parse --short HEAD) }
if (-not $SinConstruir) {
    $token = Invoke-Az acr login -n $acr --expose-token --query accessToken -o tsv
    # PowerShell 5.1 añade CRLF al usar --password-stdin; el token (de corta vida) va como argumento
    & $Contenedores login $servidor -u 00000000-0000-0000-0000-000000000000 -p $token
    if ($LASTEXITCODE -ne 0) { throw "Falló el login en $servidor" }
    foreach ($servicio in 'ms-triage', 'ms-asistente') {
        $imagen = "$servidor/vidacruz/${servicio}:$ImageTag"
        & $Contenedores build -t $imagen (Join-Path $raiz $servicio)
        if ($LASTEXITCODE -ne 0) { throw "Falló la construcción de $servicio" }
        & $Contenedores push $imagen
        if ($LASTEXITCODE -ne 0) { throw "Falló el push de $servicio" }
    }
}

# --- Infraestructura y apps ---
$parametros = @{
    '$schema'        = 'https://schema.management.azure.com/schemas/2019-04-01/deploymentParameters.json#'
    contentVersion   = '1.0.0.0'
    parameters       = @{
        acrName          = @{ value = $acr }
        imageTag         = @{ value = $ImageTag }
        slaFactor        = @{ value = $SlaFactor }
        dbPassword       = @{ value = $s.dbPassword }
        redisPassword    = @{ value = $s.redisPassword }
        geminiApiKey     = @{ value = $gemini }
        triageApiKeys    = @{ value = $apiKeys }
        asistenteApiKeys = @{ value = $apiKeys }
    }
}
# Los secretos van en un archivo temporal (no en la línea de comandos) y se borra al terminar
$archivoParametros = [IO.Path]::GetTempFileName()
try {
    $parametros | ConvertTo-Json -Depth 5 | Set-Content -Encoding utf8 $archivoParametros
    $salida = Invoke-Az deployment group create -g $ResourceGroup -n "vidacruz-$ImageTag" `
        -f (Join-Path $PSScriptRoot 'main.bicep') -p "@$archivoParametros" `
        --query properties.outputs -o json | ConvertFrom-Json
} finally {
    Remove-Item $archivoParametros -Force
}

Write-Host ''
Write-Host "ms-triage:    $($salida.triageUrl.value)"
Write-Host "ms-asistente: $($salida.asistenteUrl.value)"
Write-Host "API keys en $archivoSecretos"
