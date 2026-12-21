<#
.SYNOPSIS
  Apaga (o enciende con -Encender) el entorno de Azure para no consumir recursos cuando no se usa.

.DESCRIPTION
  Apagar: desactiva la revisión activa de cada Container App (0 réplicas, sin cobro de cómputo) y detiene
  PostgreSQL. Azure reinicia automáticamente un PostgreSQL detenido a los 7 días.
  Encender: arranca PostgreSQL, luego Kafka y Redis, y por último los microservicios.
  Kafka y Redis no tienen almacenamiento persistente: al encender empiezan vacíos. El outbox de ms-triage
  vuelve a publicar los eventos pendientes; la vista de urgencia se reconstruye con los eventos nuevos.

  Para borrar todos los recursos: az group delete -n rg-vidacruz --yes
#>
param(
    [string]$ResourceGroup = 'rg-vidacruz',
    [switch]$Encender
)

$ErrorActionPreference = 'Stop'
$postgres = az postgres flexible-server list -g $ResourceGroup --query '[0].name' -o tsv

function Set-EstadoApp([string]$app, [string]$accion) {
    $revision = az containerapp show -g $ResourceGroup -n $app --query properties.latestRevisionName -o tsv
    az containerapp revision $accion -g $ResourceGroup -n $app --revision $revision -o none
    Write-Host "$app ($revision): $accion"
}

if ($Encender) {
    az postgres flexible-server start -g $ResourceGroup -n $postgres -o none
    foreach ($app in 'kafka', 'redis', 'ms-triage', 'ms-asistente') { Set-EstadoApp $app 'activate' }
} else {
    foreach ($app in 'ms-asistente', 'ms-triage', 'redis', 'kafka') { Set-EstadoApp $app 'deactivate' }
    az postgres flexible-server stop -g $ResourceGroup -n $postgres -o none
}
Write-Host "PostgreSQL ${postgres}:$(az postgres flexible-server show -g $ResourceGroup -n $postgres --query state -o tsv)"
