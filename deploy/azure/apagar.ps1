<#
.SYNOPSIS
  Apaga (o enciende con -Encender) el entorno de Azure para no consumir recursos cuando no se usa.

.DESCRIPTION
  Apagar: desactiva las revisiones activas de cada Container App (0 réplicas, sin cobro de cómputo) y detiene
  PostgreSQL. Azure reinicia automáticamente un PostgreSQL detenido a los 7 días.
  Encender: arranca PostgreSQL, luego Kafka y Redis, y por último los microservicios.
  Kafka y Redis no tienen almacenamiento persistente: al encender empiezan vacíos. El outbox de ms-triage
  vuelve a publicar los eventos pendientes; la vista de urgencia se reconstruye con los eventos nuevos.
  Cada llamada a Azure se reintenta ante errores de red, y al final se verifica el estado real.

  Para borrar todos los recursos: az group delete -n rg-vidacruz --yes
#>
param(
    [string]$ResourceGroup = 'rg-vidacruz',
    [switch]$Encender
)

$ErrorActionPreference = 'Stop'

function Invoke-AzReintento {
    for ($intento = 1; $intento -le 4; $intento++) {
        $salida = & az @args 2>$null
        if ($LASTEXITCODE -eq 0) { return $salida }
        Write-Host "  reintento $intento de: az $($args[0..2] -join ' ')"
        Start-Sleep -Seconds (5 * $intento)
    }
    throw "Falló tras 4 intentos: az $($args -join ' ')"
}

function Get-Revision([string]$app) {
    Invoke-AzReintento containerapp show -g $ResourceGroup -n $app --query properties.latestRevisionName -o tsv
}

function Get-Activas([string]$app) {
    @(Invoke-AzReintento containerapp revision list -g $ResourceGroup -n $app --query "[?properties.active].name" -o tsv)
}

$postgres = Invoke-AzReintento postgres flexible-server list -g $ResourceGroup --query '[0].name' -o tsv

if ($Encender) {
    if ((Invoke-AzReintento postgres flexible-server show -g $ResourceGroup -n $postgres --query state -o tsv) -ne 'Ready') {
        Invoke-AzReintento postgres flexible-server start -g $ResourceGroup -n $postgres -o none | Out-Null
    }
    foreach ($app in 'kafka', 'redis', 'ms-triage', 'ms-asistente') {
        $revision = Get-Revision $app
        if ((Get-Activas $app) -notcontains $revision) {
            Invoke-AzReintento containerapp revision activate -g $ResourceGroup -n $app --revision $revision -o none | Out-Null
        }
        Write-Host "$app ($revision): activa"
    }
} else {
    foreach ($app in 'ms-asistente', 'ms-triage', 'redis', 'kafka') {
        foreach ($revision in (Get-Activas $app | Where-Object { $_ })) {
            Invoke-AzReintento containerapp revision deactivate -g $ResourceGroup -n $app --revision $revision -o none | Out-Null
        }
        Write-Host "${app}: desactivada"
    }
    if ((Invoke-AzReintento postgres flexible-server show -g $ResourceGroup -n $postgres --query state -o tsv) -ne 'Stopped') {
        Invoke-AzReintento postgres flexible-server stop -g $ResourceGroup -n $postgres -o none | Out-Null
    }
}

Write-Host ''
Write-Host 'Estado final:'
foreach ($app in 'kafka', 'redis', 'ms-triage', 'ms-asistente') {
    $activas = (Get-Activas $app | Where-Object { $_ }) -join ', '
    Write-Host ("  {0,-13} {1}" -f $app, $(if ($activas) { "activa ($activas)" } else { 'apagada' }))
}
Write-Host ("  {0,-13} {1}" -f 'postgres', (Invoke-AzReintento postgres flexible-server show -g $ResourceGroup -n $postgres --query state -o tsv))
