// Infraestructura de VidaCruz en Azure Container Apps.
// El registro de imágenes (ACR) se crea antes con desplegar.ps1, porque las imágenes deben existir al crear las apps.

targetScope = 'resourceGroup'

@description('Región. Central US: la suscripción gratuita no puede crear PostgreSQL en East US / East US 2.')
param location string = resourceGroup().location

@description('Nombre del ACR existente (desplegar.ps1 lo crea).')
param acrName string

@description('Tag de las imágenes de ms-triage y ms-asistente (por defecto el commit corto).')
param imageTag string

@secure()
param dbPassword string

@secure()
param geminiApiKey string

@secure()
@description('Formato clave:ROL separadas por comas.')
param triageApiKeys string

@secure()
param asistenteApiKeys string

@secure()
param redisPassword string

@description('Webhook de alertas (Teams/Slack/Discord). Vacío = deshabilitado.')
@secure()
param alertasWebhookUrl string = ''

@description('Factor del SLA: 1.0 = tiempos reales; 0.1 = demo (CRITICO vence en 30 s).')
param slaFactor string = '1.0'

var sufijo = uniqueString(resourceGroup().id)
var acrServer = '${acrName}.azurecr.io'
var dbUser = 'triage'
var dbName = 'triage'

resource acr 'Microsoft.ContainerRegistry/registries@2023-07-01' existing = {
  name: acrName
}

// --- Observabilidad: los logs JSON (ECS) de las apps llegan a Log Analytics ---
resource logs 'Microsoft.OperationalInsights/workspaces@2023-09-01' = {
  name: 'log-vidacruz'
  location: location
  properties: {
    sku: { name: 'PerGB2018' }
    retentionInDays: 30
    workspaceCapping: { dailyQuotaGb: 1 }
  }
}

// --- Red: el ingress TCP (Kafka, Redis) exige un environment con VNet propia ---
resource vnet 'Microsoft.Network/virtualNetworks@2024-05-01' = {
  name: 'vnet-vidacruz'
  location: location
  properties: {
    addressSpace: { addressPrefixes: [ '10.40.0.0/16' ] }
    subnets: [
      {
        name: 'snet-aca'
        properties: {
          addressPrefix: '10.40.0.0/23'
          delegations: [
            { name: 'aca', properties: { serviceName: 'Microsoft.App/environments' } }
          ]
        }
      }
    ]
  }
}

resource env 'Microsoft.App/managedEnvironments@2024-03-01' = {
  name: 'cae-vidacruz'
  location: location
  properties: {
    workloadProfiles: [
      { name: 'Consumption', workloadProfileType: 'Consumption' }
    ]
    vnetConfiguration: {
      infrastructureSubnetId: vnet.properties.subnets[0].id
      internal: false
    }
    appLogsConfiguration: {
      destination: 'log-analytics'
      logAnalyticsConfiguration: {
        customerId: logs.properties.customerId
        sharedKey: logs.listKeys().primarySharedKey
      }
    }
  }
}

// --- Identidad para descargar imágenes del ACR sin credenciales ---
resource identidad 'Microsoft.ManagedIdentity/userAssignedIdentities@2023-01-31' = {
  name: 'id-vidacruz-acr'
  location: location
}

resource acrPull 'Microsoft.Authorization/roleAssignments@2022-04-01' = {
  name: guid(acr.id, identidad.id, 'acrpull')
  scope: acr
  properties: {
    principalId: identidad.properties.principalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', '7f951dda-4ed3-4680-a7ca-43fe172d538d')
  }
}

// --- PostgreSQL Flexible Server B1ms (incluido 12 meses en la cuenta gratuita) ---
resource postgres 'Microsoft.DBforPostgreSQL/flexibleServers@2024-08-01' = {
  name: 'psql-vidacruz-${sufijo}'
  location: location
  sku: { name: 'Standard_B1ms', tier: 'Burstable' }
  properties: {
    version: '16'
    administratorLogin: dbUser
    administratorLoginPassword: dbPassword
    storage: { storageSizeGB: 32, autoGrow: 'Disabled' }
    backup: { backupRetentionDays: 7, geoRedundantBackup: 'Disabled' }
    highAvailability: { mode: 'Disabled' }
    network: { publicNetworkAccess: 'Enabled' }
  }
}

resource postgresDb 'Microsoft.DBforPostgreSQL/flexibleServers/databases@2024-08-01' = {
  parent: postgres
  name: dbName
}

// Azure solo permite extensiones de la lista azure.extensions; la migración V1 crea pgcrypto
resource postgresExtensiones 'Microsoft.DBforPostgreSQL/flexibleServers/configurations@2024-08-01' = {
  parent: postgres
  name: 'azure.extensions'
  properties: { value: 'PGCRYPTO', source: 'user-override' }
}

// 0.0.0.0 = permitir servicios de Azure. La conexión exige TLS (require_secure_transport=on por defecto).
resource postgresFirewall 'Microsoft.DBforPostgreSQL/flexibleServers/firewallRules@2024-08-01' = {
  parent: postgres
  name: 'AllowAzureServices'
  properties: { startIpAddress: '0.0.0.0', endIpAddress: '0.0.0.0' }
}

var registro = [
  { server: acrServer, identity: identidad.id }
]

// --- Kafka (KRaft, 1 nodo, almacenamiento efímero): ingress TCP interno ---
resource kafka 'Microsoft.App/containerApps@2024-03-01' = {
  name: 'kafka'
  location: location
  identity: { type: 'UserAssigned', userAssignedIdentities: { '${identidad.id}': {} } }
  dependsOn: [ acrPull ]
  properties: {
    environmentId: env.id
    workloadProfileName: 'Consumption'
    configuration: {
      registries: registro
      ingress: { external: false, transport: 'tcp', targetPort: 9092, exposedPort: 9092 }
    }
    template: {
      containers: [
        {
          name: 'kafka'
          image: '${acrServer}/infra/kafka:3.9.1'
          resources: { cpu: json('0.5'), memory: '1Gi' }
          env: [
            { name: 'KAFKA_NODE_ID', value: '1' }
            { name: 'KAFKA_PROCESS_ROLES', value: 'broker,controller' }
            { name: 'KAFKA_LISTENERS', value: 'PLAINTEXT://:9092,CONTROLLER://:9093' }
            { name: 'KAFKA_ADVERTISED_LISTENERS', value: 'PLAINTEXT://kafka:9092' }
            { name: 'KAFKA_LISTENER_SECURITY_PROTOCOL_MAP', value: 'CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT' }
            { name: 'KAFKA_CONTROLLER_LISTENER_NAMES', value: 'CONTROLLER' }
            { name: 'KAFKA_CONTROLLER_QUORUM_VOTERS', value: '1@localhost:9093' }
            { name: 'KAFKA_INTER_BROKER_LISTENER_NAME', value: 'PLAINTEXT' }
            { name: 'KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR', value: '1' }
            { name: 'KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR', value: '1' }
            { name: 'KAFKA_TRANSACTION_STATE_LOG_MIN_ISR', value: '1' }
            { name: 'KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS', value: '0' }
            // Sin kafka-init en Azure: los topics se crean al primer uso con 3 particiones
            { name: 'KAFKA_AUTO_CREATE_TOPICS_ENABLE', value: 'true' }
            { name: 'KAFKA_NUM_PARTITIONS', value: '3' }
            { name: 'KAFKA_LOG_RETENTION_HOURS', value: '168' }
            { name: 'KAFKA_HEAP_OPTS', value: '-Xmx512m -Xms256m' }
          ]
          probes: [
            { type: 'Liveness', tcpSocket: { port: 9092 }, initialDelaySeconds: 20, periodSeconds: 15 }
            { type: 'Readiness', tcpSocket: { port: 9092 }, initialDelaySeconds: 10, periodSeconds: 10 }
          ]
        }
      ]
      scale: { minReplicas: 1, maxReplicas: 1 }
    }
  }
}

// --- Redis (vista de urgencia y deduplicación de alertas): ingress TCP interno con contraseña ---
resource redis 'Microsoft.App/containerApps@2024-03-01' = {
  name: 'redis'
  location: location
  identity: { type: 'UserAssigned', userAssignedIdentities: { '${identidad.id}': {} } }
  dependsOn: [ acrPull ]
  properties: {
    environmentId: env.id
    workloadProfileName: 'Consumption'
    configuration: {
      registries: registro
      secrets: [ { name: 'redis-password', value: redisPassword } ]
      ingress: { external: false, transport: 'tcp', targetPort: 6379, exposedPort: 6379 }
    }
    template: {
      containers: [
        {
          name: 'redis'
          image: '${acrServer}/infra/redis:7-alpine'
          command: [ 'sh', '-c', 'exec redis-server --requirepass "$REDIS_PASSWORD"' ]
          resources: { cpu: json('0.25'), memory: '0.5Gi' }
          env: [ { name: 'REDIS_PASSWORD', secretRef: 'redis-password' } ]
          probes: [
            { type: 'Liveness', tcpSocket: { port: 6379 }, periodSeconds: 15 }
          ]
        }
      ]
      scale: { minReplicas: 1, maxReplicas: 1 }
    }
  }
}

var probesJava = [
  { type: 'Startup', httpGet: { path: '/actuator/health/liveness', port: 0 }, periodSeconds: 5, failureThreshold: 36 }
  { type: 'Liveness', httpGet: { path: '/actuator/health/liveness', port: 0 }, periodSeconds: 15, failureThreshold: 3 }
  { type: 'Readiness', httpGet: { path: '/actuator/health/readiness', port: 0 }, periodSeconds: 10, failureThreshold: 3 }
]

// --- ms-triage ---
resource triage 'Microsoft.App/containerApps@2024-03-01' = {
  name: 'ms-triage'
  location: location
  identity: { type: 'UserAssigned', userAssignedIdentities: { '${identidad.id}': {} } }
  dependsOn: [ acrPull, postgresDb, postgresFirewall, postgresExtensiones ]
  properties: {
    environmentId: env.id
    workloadProfileName: 'Consumption'
    configuration: {
      registries: registro
      secrets: [
        { name: 'db-password', value: dbPassword }
        { name: 'api-keys', value: triageApiKeys }
      ]
      ingress: { external: true, transport: 'http', targetPort: 8081, allowInsecure: false }
    }
    template: {
      containers: [
        {
          name: 'ms-triage'
          image: '${acrServer}/vidacruz/ms-triage:${imageTag}'
          resources: { cpu: json('0.5'), memory: '1Gi' }
          env: [
            { name: 'DB_HOST', value: postgres.properties.fullyQualifiedDomainName }
            { name: 'DB_NAME', value: dbName }
            { name: 'DB_USERNAME', value: dbUser }
            { name: 'DB_PASSWORD', secretRef: 'db-password' }
            { name: 'DB_SSL_MODE', value: 'require' }
            { name: 'KAFKA_BOOTSTRAP_SERVERS', value: 'kafka:9092' }
            { name: 'TRIAGE_API_KEYS', secretRef: 'api-keys' }
            { name: 'TRIAGE_SLA_FACTOR', value: slaFactor }
            { name: 'LOG_FORMAT', value: 'ecs' }
          ]
          probes: [for p in probesJava: union(p, { httpGet: { path: p.httpGet.path, port: 8081 } })]
        }
      ]
      scale: { minReplicas: 1, maxReplicas: 2 }
    }
  }
}

// --- ms-asistente ---
resource asistente 'Microsoft.App/containerApps@2024-03-01' = {
  name: 'ms-asistente'
  location: location
  identity: { type: 'UserAssigned', userAssignedIdentities: { '${identidad.id}': {} } }
  dependsOn: [ acrPull ]
  properties: {
    environmentId: env.id
    workloadProfileName: 'Consumption'
    configuration: {
      registries: registro
      secrets: concat([
        { name: 'gemini-api-key', value: geminiApiKey }
        { name: 'api-keys', value: asistenteApiKeys }
        { name: 'redis-password', value: redisPassword }
      ], empty(alertasWebhookUrl) ? [] : [
        { name: 'webhook-url', value: alertasWebhookUrl }
      ])
      ingress: { external: true, transport: 'http', targetPort: 8082, allowInsecure: false }
    }
    template: {
      containers: [
        {
          name: 'ms-asistente'
          image: '${acrServer}/vidacruz/ms-asistente:${imageTag}'
          resources: { cpu: json('0.5'), memory: '1Gi' }
          env: concat([
            { name: 'GEMINI_API_KEY', secretRef: 'gemini-api-key' }
            { name: 'ASISTENTE_API_KEYS', secretRef: 'api-keys' }
            { name: 'REDIS_HOST', value: 'redis' }
            { name: 'REDIS_PASSWORD', secretRef: 'redis-password' }
            { name: 'KAFKA_BOOTSTRAP_SERVERS', value: 'kafka:9092' }
            { name: 'LOG_FORMAT', value: 'ecs' }
          ], empty(alertasWebhookUrl) ? [] : [
            { name: 'ALERTAS_WEBHOOK_URL', secretRef: 'webhook-url' }
          ])
          probes: [for p in probesJava: union(p, { httpGet: { path: p.httpGet.path, port: 8082 } })]
        }
      ]
      // 1 réplica: el canal SSE es en memoria; con más réplicas cada una tendría sus propios suscriptores
      scale: { minReplicas: 1, maxReplicas: 1 }
    }
  }
}

output triageUrl string = 'https://${triage.properties.configuration.ingress.fqdn}'
output asistenteUrl string = 'https://${asistente.properties.configuration.ingress.fqdn}'
output postgresHost string = postgres.properties.fullyQualifiedDomainName
