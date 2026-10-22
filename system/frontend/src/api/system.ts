import type { SystemStatus } from '../types'

export async function fetchSystemStatus(signal?: AbortSignal): Promise<SystemStatus> {
  const response = await fetch('/api/v1/system/status', {
    method: 'GET',
    credentials: 'same-origin',
    headers: {
      Accept: 'application/json',
    },
    signal,
  })

  if (!response.ok) {
    throw new Error(`System status request failed with HTTP ${response.status}`)
  }

  return (await response.json()) as SystemStatus
}
