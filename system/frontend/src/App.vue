<script setup lang="ts">
import { computed, markRaw, onMounted, ref } from 'vue'
import {
  BadgeCheck,
  Bell,
  BookOpenCheck,
  CheckCircle2,
  ChevronRight,
  CircleAlert,
  CircleHelp,
  CloudCog,
  Database,
  FileLock2,
  FolderLock,
  KeyRound,
  LayoutDashboard,
  ListChecks,
  PackageSearch,
  RefreshCw,
  ScrollText,
  ShieldCheck,
  UserRound,
} from '@lucide/vue'
import { fetchSystemStatus } from './api/system'
import type { IntegrationState, SystemStatus } from './types'

type LoadState = 'loading' | 'ready' | 'error'

interface NavigationItem {
  id: string
  label: string
  icon: object
  available: boolean
  phase?: string
}

const navigationItems: NavigationItem[] = [
  { id: 'dashboard', label: '工作台', icon: markRaw(LayoutDashboard), available: true },
  {
    id: 'products',
    label: '产品与证书',
    icon: markRaw(PackageSearch),
    available: false,
    phase: '第 8 步',
  },
  {
    id: 'standards',
    label: '标准法规',
    icon: markRaw(BookOpenCheck),
    available: false,
    phase: '第 8 步',
  },
  {
    id: 'progress',
    label: '认证进度',
    icon: markRaw(ListChecks),
    available: false,
    phase: '第 9 步',
  },
  {
    id: 'files',
    label: '文件中心',
    icon: markRaw(FolderLock),
    available: false,
    phase: '第 8 步',
  },
  {
    id: 'permissions',
    label: '权限管理',
    icon: markRaw(ShieldCheck),
    available: false,
    phase: '第 6 步',
  },
  {
    id: 'audit',
    label: '审计日志',
    icon: markRaw(ScrollText),
    available: false,
    phase: '第 9 步',
  },
]

const integrationItems = [
  {
    key: 'identity' as const,
    label: '身份与权限',
    detail: '公司 SSO、工号映射与服务端授权',
    icon: markRaw(KeyRound),
  },
  {
    key: 'database' as const,
    label: 'MySQL 数据库',
    detail: '版本、高可用、账号与备份标准',
    icon: markRaw(Database),
  },
  {
    key: 'fileStorage' as const,
    label: '私有文件存储',
    detail: '原件、扫描、版本与受控下载',
    icon: markRaw(FileLock2),
  },
  {
    key: 'notification' as const,
    label: '企业微信通知',
    detail: '审批结果、导出通知与失败重试',
    icon: markRaw(CloudCog),
  },
]

const deliverySteps = [
  { label: '身份、组织与权限底座', owner: '第 6 步', tone: 'next' },
  { label: '数据与文件迁移', owner: '第 7 步', tone: 'planned' },
  { label: '只读业务闭环', owner: '第 8 步', tone: 'planned' },
  { label: '维护、审批、审计与通知', owner: '第 9 步', tone: 'planned' },
]

const status = ref<SystemStatus>()
const loadState = ref<LoadState>('loading')
const errorMessage = ref('')
const lastLoadedAt = ref('')

const securityModeLabel = computed(() =>
  status.value?.securityMode === 'DEFAULT_DENY' ? '默认拒绝' : '待确认',
)

const environmentLabel = computed(() => {
  if (!status.value) return '--'
  const labels: Record<string, string> = {
    local: '本地开发',
    integration: '集成测试',
    staging: '预生产',
    production: '生产',
  }
  return labels[status.value.environment] ?? status.value.environment
})

const loadedTimeLabel = computed(() => {
  if (!lastLoadedAt.value) return '尚未读取'
  return `最近读取 ${lastLoadedAt.value}`
})

function stateLabel(state: IntegrationState | undefined) {
  const labels: Record<IntegrationState, string> = {
    PENDING: '待配置',
    READY: '已就绪',
    DEGRADED: '异常',
  }
  return state ? labels[state] : '--'
}

function stateClass(state: IntegrationState | undefined) {
  return state ? state.toLowerCase() : 'loading'
}

async function loadStatus() {
  loadState.value = 'loading'
  errorMessage.value = ''

  try {
    status.value = await fetchSystemStatus()
    lastLoadedAt.value = new Intl.DateTimeFormat('zh-CN', {
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
      hour12: false,
    }).format(new Date())
    loadState.value = 'ready'
  } catch (error) {
    loadState.value = 'error'
    errorMessage.value = error instanceof Error ? error.message : '系统状态读取失败'
  }
}

onMounted(loadStatus)
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand">
        <span class="brand-mark" aria-hidden="true">
          <BadgeCheck :size="25" :stroke-width="1.8" />
        </span>
        <span class="brand-copy">
          <strong>CCC 管理工作台</strong>
          <small>产品认证信息库</small>
        </span>
      </div>

      <nav class="primary-nav" aria-label="主导航">
        <button
          v-for="item in navigationItems"
          :key="item.id"
          class="nav-item"
          :class="{ active: item.id === 'dashboard', locked: !item.available }"
          type="button"
          :disabled="!item.available"
          :aria-current="item.id === 'dashboard' ? 'page' : undefined"
          :title="item.available ? item.label : `${item.label}将在${item.phase}接入`"
        >
          <component :is="item.icon" :size="18" :stroke-width="1.8" aria-hidden="true" />
          <span>{{ item.label }}</span>
          <small v-if="item.phase">{{ item.phase }}</small>
        </button>
      </nav>

      <div class="sidebar-footer">
        <div class="phase-heading">
          <span>正式化进度</span>
          <strong>5 / 13</strong>
        </div>
        <div class="phase-track" aria-label="正式化进度第 5 步，共 13 步">
          <span></span>
        </div>
        <p>工程骨架与交付流水线</p>
      </div>
    </aside>

    <div class="workspace">
      <header class="topbar">
        <div class="breadcrumb">
          <span>正式系统</span>
          <ChevronRight :size="14" aria-hidden="true" />
          <strong>工作台</strong>
        </div>

        <div class="topbar-actions">
          <span class="identity-state">
            <UserRound :size="16" aria-hidden="true" />
            身份接入待配置
          </span>
          <button class="icon-button" type="button" title="通知中心（后续接入）" aria-label="通知中心">
            <Bell :size="18" />
          </button>
          <button class="icon-button" type="button" title="帮助（后续接入）" aria-label="帮助">
            <CircleHelp :size="18" />
          </button>
        </div>
      </header>

      <main class="main-content">
        <section class="page-heading">
          <div>
            <p class="eyebrow">系统工程骨架</p>
            <h1>工作台</h1>
            <p class="heading-copy">查看当前运行环境、集成边界和后续建设状态。</p>
          </div>

          <button class="primary-button" type="button" :disabled="loadState === 'loading'" @click="loadStatus">
            <RefreshCw :size="17" :class="{ spinning: loadState === 'loading' }" aria-hidden="true" />
            {{ loadState === 'loading' ? '正在刷新' : '刷新状态' }}
          </button>
        </section>

        <div v-if="loadState === 'error'" class="alert" role="alert">
          <CircleAlert :size="19" aria-hidden="true" />
          <div>
            <strong>运行状态暂不可用</strong>
            <p>{{ errorMessage }}。页面骨架仍可用于界面检查。</p>
          </div>
        </div>

        <section class="status-strip" data-testid="system-status" aria-label="系统运行状态">
          <div class="status-metric">
            <span>服务</span>
            <strong>{{ status?.service ?? '--' }}</strong>
          </div>
          <div class="status-metric">
            <span>环境</span>
            <strong>{{ environmentLabel }}</strong>
          </div>
          <div class="status-metric">
            <span>版本</span>
            <strong>{{ status?.version ?? '--' }}</strong>
          </div>
          <div class="status-metric">
            <span>安全边界</span>
            <strong class="safe-state">
              <CheckCircle2 :size="16" aria-hidden="true" />
              {{ securityModeLabel }}
            </strong>
          </div>
          <div class="status-meta">
            <span>{{ loadedTimeLabel }}</span>
            <span>{{ status?.runtimeRole === 'worker' ? 'Worker 角色' : 'Web 角色' }}</span>
          </div>
        </section>

        <div class="content-grid">
          <section class="panel integrations-panel">
            <div class="panel-heading">
              <div>
                <p class="eyebrow">运行依赖</p>
                <h2>集成边界</h2>
              </div>
              <span class="outline-badge">未接生产</span>
            </div>

            <div class="integration-list">
              <div v-for="item in integrationItems" :key="item.key" class="integration-row">
                <span class="integration-icon" aria-hidden="true">
                  <component :is="item.icon" :size="19" :stroke-width="1.8" />
                </span>
                <span class="integration-copy">
                  <strong>{{ item.label }}</strong>
                  <small>{{ item.detail }}</small>
                </span>
                <span
                  class="state-badge"
                  :class="stateClass(status?.integrations[item.key])"
                  :data-testid="`integration-${item.key}`"
                >
                  {{ stateLabel(status?.integrations[item.key]) }}
                </span>
              </div>
            </div>
          </section>

          <section class="panel boundary-panel">
            <div class="panel-heading">
              <div>
                <p class="eyebrow">安全基线</p>
                <h2>当前边界</h2>
              </div>
              <ShieldCheck :size="21" aria-hidden="true" />
            </div>

            <dl class="boundary-list">
              <div>
                <dt>身份来源</dt>
                <dd>公司单点登录，工号为唯一人员映射键</dd>
              </div>
              <div>
                <dt>授权位置</dt>
                <dd>服务端角色与数据范围校验</dd>
              </div>
              <div>
                <dt>OA 接入</dt>
                <dd>仅提供网页入口，不传递权限结论</dd>
              </div>
              <div>
                <dt>文件数据</dt>
                <dd>私有存储，数据库不保存文件正文</dd>
              </div>
            </dl>
          </section>
        </div>

        <section class="panel delivery-panel">
          <div class="panel-heading">
            <div>
              <p class="eyebrow">交付路线</p>
              <h2>后续建设顺序</h2>
            </div>
            <span class="route-note">当前停在工程骨架，不提前接入真实数据</span>
          </div>

          <div class="delivery-list">
            <div v-for="step in deliverySteps" :key="step.label" class="delivery-row">
              <span class="delivery-marker" :class="step.tone"></span>
              <strong>{{ step.label }}</strong>
              <span>{{ step.owner }}</span>
              <ChevronRight :size="16" aria-hidden="true" />
            </div>
          </div>
        </section>
      </main>
    </div>
  </div>
</template>
