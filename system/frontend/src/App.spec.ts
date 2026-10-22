import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App.vue'

const systemStatus = {
  service: 'ccc-management',
  version: '0.1.0-SNAPSHOT',
  environment: 'local',
  runtimeRole: 'web',
  securityMode: 'DEFAULT_DENY',
  integrations: {
    identity: 'PENDING',
    database: 'PENDING',
    fileStorage: 'PENDING',
    notification: 'PENDING',
  },
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('system workbench', () => {
  it('shows runtime status and pending integration boundaries', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      json: async () => systemStatus,
    })
    vi.stubGlobal('fetch', fetchMock)

    const wrapper = mount(App)
    await flushPromises()

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/system/status',
      expect.objectContaining({ credentials: 'same-origin' }),
    )
    expect(wrapper.get('[data-testid="system-status"]').text()).toContain('ccc-management')
    expect(wrapper.get('[data-testid="system-status"]').text()).toContain('默认拒绝')
    expect(wrapper.get('[data-testid="integration-identity"]').text()).toBe('待配置')
    expect(wrapper.get('[data-testid="integration-database"]').text()).toBe('待配置')
  })

  it('keeps the workbench visible when the status API is unavailable', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('network unavailable')))

    const wrapper = mount(App)
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toContain('运行状态暂不可用')
    expect(wrapper.get('h1').text()).toBe('工作台')
    expect(wrapper.get('[data-testid="system-status"]').text()).toContain('--')
  })
})
