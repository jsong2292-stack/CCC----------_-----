export type IntegrationState = 'PENDING' | 'READY' | 'DEGRADED'

export interface SystemStatus {
  service: string
  version: string
  environment: string
  runtimeRole: 'web' | 'worker'
  securityMode: 'DEFAULT_DENY'
  integrations: Record<'identity' | 'database' | 'fileStorage' | 'notification', IntegrationState>
}
