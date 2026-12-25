<template>
  <el-container class="layout-root">
    <!-- ===== 左侧菜单 ===== -->
    <el-aside class="sidebar" :class="{ collapsed: isCollapse }">
      <div class="sidebar-header">
        <div class="brand-logo">
          <span class="brand-mark">
            <img v-if="logoOk" class="brand-img" src="/logo.png" alt="logo" @error="logoOk = false" />
            <el-icon v-else :size="19"><Cpu /></el-icon>
          </span>
          <transition name="fade-slide">
            <div v-show="!isCollapse" class="brand-info">
              <span class="brand-kicker"><i></i>VIRTUAL PATH</span>
              <span class="brand-title">MES<span class="brand-sub">{{ $t('制造执行系统') }}</span></span>
            </div>
          </transition>
        </div>
        <button
          class="collapse-btn"
          type="button"
          :aria-label="isCollapse ? $t('展开侧边栏') : $t('收起侧边栏')"
          :title="isCollapse ? $t('展开侧边栏') : $t('收起侧边栏')"
          @click="toggleCollapse"
        >
          <el-icon :size="13"><DArrowLeft v-if="!isCollapse" /><DArrowRight v-else /></el-icon>
        </button>
      </div>

      <!-- 菜单搜索 / 命令面板入口 -->
      <div class="sidebar-search-wrap">
        <button
          v-if="!isCollapse"
          type="button"
          class="search-trigger"
          :title="$t('搜索页面或功能')"
          @click="openCommand"
        >
          <el-icon><Search /></el-icon>
          <span>{{ $t('搜索功能') }}</span>
          <kbd>{{ hotkeyLabel }}</kbd>
        </button>
        <el-tooltip v-else :content="$t('搜索功能')" placement="right" :show-after="150">
          <button type="button" class="search-trigger search-trigger--icon" :aria-label="$t('搜索功能')" :title="$t('搜索功能')" @click="openCommand">
            <el-icon><Search /></el-icon>
          </button>
        </el-tooltip>
      </div>

      <!-- 自定义分组导航 -->
      <nav class="menu-scroll" :aria-label="$t('主导航')">
        <div v-for="(group, gi) in visibleMenuGroups" :key="group.title" class="nav-group">
          <button
            v-if="!isCollapse"
            type="button"
            class="nav-group-head"
            :aria-expanded="!isGroupCollapsed(group.title)"
            @click="toggleGroup(group.title)"
          >
            <span class="nav-group-label">{{ $t(group.title) }}</span>
            <el-icon class="nav-group-chevron" :class="{ collapsed: isGroupCollapsed(group.title) }"><ArrowDown /></el-icon>
          </button>
          <div v-else-if="gi > 0" class="nav-group-sep"></div>
          <div v-show="isCollapse || !isGroupCollapsed(group.title)" class="nav-items">
            <el-tooltip
              v-for="item in group.items"
              :key="item.path"
              :content="$t(item.title)"
              :disabled="!isCollapse"
              placement="right"
              :show-after="150"
              :hide-after="0"
            >
              <button
                type="button"
                class="nav-item"
                :class="{ active: route.path === item.path }"
                :aria-current="route.path === item.path ? 'page' : undefined"
                @click="navigateTo(item.path)"
              >
                <el-icon class="nav-icon"><component :is="item.icon" /></el-icon>
                <span v-if="!isCollapse" class="nav-label">{{ $t(item.title) }}</span>
              </button>
            </el-tooltip>
          </div>
        </div>
      </nav>

      <!-- 侧边栏底部版本信息 -->
      <div v-show="!isCollapse" class="sidebar-footer">
        <span class="sf-ver">MES v{{ appVersion }}</span>
        <span class="sf-dot">·</span>
        <span class="sf-copy">© 2026 Virtual Path</span>
      </div>
    </el-aside>

    <!-- ===== 主区域 ===== -->
    <el-container class="main-area">
      <!-- 顶部栏 -->
      <header class="topbar">
        <div class="topbar-left">
          <span class="breadcrumb-parent">{{ $t(pageGroup) }}</span>
          <el-icon class="breadcrumb-sep"><ArrowRight /></el-icon>
          <span class="breadcrumb-current">{{ $t(currentTabLabel) }}</span>
        </div>
        <div class="topbar-right">
          <el-popover placement="bottom-end" :width="366" trigger="click" popper-class="mes-notice-popover" :show-arrow="false">
            <template #reference>
              <button class="topbar-btn notice-btn" :aria-label="noticeStore.unread ? $t('通知中心，{n} 条未读', { n: noticeStore.unread }) : $t('通知中心')" :title="$t('通知中心')">
                <el-badge :value="noticeStore.unread" :max="99" :hidden="noticeStore.unread === 0" class="notice-badge">
                  <el-icon><Bell /></el-icon>
                </el-badge>
              </button>
            </template>
            <div class="notice-panel">
              <div class="notice-head">
                <div class="notice-head-title">
                  {{ $t('通知中心') }}
                  <span v-if="noticeStore.unread" class="notice-unread">{{ $t('{n} 条未读', { n: noticeStore.unread }) }}</span>
                </div>
                <div class="notice-head-actions">
                  <button :disabled="!noticeStore.notifications.length" @click="noticeStore.markAllRead()">{{ $t('全部已读') }}</button>
                  <button :disabled="!noticeStore.notifications.length" @click="noticeStore.clearAll()">{{ $t('清空') }}</button>
                </div>
              </div>
              <div v-if="!noticeStore.notifications.length" class="notice-empty">
                <el-icon :size="22"><Bell /></el-icon>
                <span>{{ $t('暂无通知') }}</span>
              </div>
              <div v-else class="notice-list">
                <div
                  v-for="n in noticeStore.notifications"
                  :key="n.id"
                  class="notice-item"
                  :class="[n.type, { unread: !n.read }]"
                  @click="noticeStore.markRead(n.id)"
                >
                  <span class="notice-dot"></span>
                  <div class="notice-main">
                    <div class="notice-item-top">
                      <span class="notice-item-title">{{ n.title }}</span>
                      <span class="notice-item-time">{{ noticeTime(n.time) }}</span>
                    </div>
                    <div class="notice-item-msg">{{ n.message }}</div>
                    <div class="notice-item-meta">{{ $t(NOTICE_TYPE_LABEL[n.type] || n.type) }}</div>
                  </div>
                </div>
              </div>
            </div>
          </el-popover>
          <el-tooltip :content="themeStore.isDark ? $t('切换亮色模式') : $t('切换暗色模式')" placement="bottom">
            <button class="topbar-btn" :aria-label="themeStore.isDark ? $t('切换亮色模式') : $t('切换暗色模式')" :title="themeStore.isDark ? $t('切换亮色模式') : $t('切换暗色模式')" @click="themeStore.toggleTheme()">
              <el-icon><Sunny v-if="themeStore.isDark" /><Moon v-else /></el-icon>
            </button>
          </el-tooltip>
          <el-dropdown trigger="click" @command="handleCommand">
            <div class="user-card">
              <div class="user-avatar-small">{{ userInitial }}</div>
              <div class="user-meta">
                <span class="user-name">{{ userStore.userInfo?.username || $t('管理员') }}</span>
                <span class="user-role">{{ roleLabel }}</span>
              </div>
            </div>
            <template #dropdown>
              <el-dropdown-menu class="dd-menu">
                <el-dropdown-item command="profile"><el-icon><User /></el-icon>{{ $t('个人中心') }}</el-dropdown-item>
                <el-dropdown-item command="settings"><el-icon><Setting /></el-icon>{{ $t('系统设置') }}</el-dropdown-item>
                <el-dropdown-item divided command="logout"><el-icon><SwitchButton /></el-icon>{{ $t('退出登录') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <!-- 标签栏 -->
      <div v-if="tabs.length" class="tabbar">
        <div ref="tabScrollRef" class="tab-scroll">
          <div
            v-for="tab in tabs"
            :key="tab.path"
            class="tab-item"
            :class="{ active: tab.path === route.path }"
            @click="switchTab(tab)"
            @mouseup.middle="closeTab(tab)"
          >
            <span class="tab-dot" :class="{ on: tab.path === route.path }"></span>
            <span class="tab-label">{{ $t(tab.label) }}</span>
            <span v-if="tabs.length > 1" class="tab-close" @click.stop="closeTab(tab)">
              <el-icon><Close /></el-icon>
            </span>
          </div>
        </div>
        <div class="tab-dropdown">
          <el-dropdown trigger="click" @command="handleTabCommand">
            <button class="topbar-btn" style="width:28px;height:28px" :aria-label="$t('标签页操作')" :title="$t('标签页操作')">
              <el-icon><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu class="dd-menu">
                <el-dropdown-item command="closeOther">{{ $t('关闭其他') }}</el-dropdown-item>
                <el-dropdown-item command="closeAll">{{ $t('关闭所有') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>

      <!-- 内容区 -->
      <el-main class="content-area">
        <router-view v-slot="{ Component }">
          <transition name="page-fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </el-container>

    <!-- ===== 功能搜索 / 命令面板（Ctrl/Cmd + K） ===== -->
    <Teleport to="body">
      <Transition name="cmdk-fade">
        <div v-if="commandOpen" class="cmdk-overlay" @mousedown.self="closeCommand">
          <div class="cmdk-panel" role="dialog" aria-modal="true" :aria-label="$t('功能搜索')">
            <div class="cmdk-search">
              <el-icon class="cmdk-search-icon"><Search /></el-icon>
              <input
                ref="commandInputRef"
                v-model="commandQuery"
                class="cmdk-input"
                type="text"
                :placeholder="$t('搜索页面或功能…')"
                autocomplete="off"
                @keydown.down.prevent="moveCommand(1)"
                @keydown.up.prevent="moveCommand(-1)"
                @keydown.enter.prevent="runActiveCommand"
                @keydown.esc.prevent="closeCommand"
              />
              <kbd class="cmdk-kbd">ESC</kbd>
            </div>
            <div v-if="commandResults.length" class="cmdk-list">
              <button
                v-for="(r, idx) in commandResults"
                :key="r.path"
                type="button"
                class="cmdk-item"
                :class="{ active: idx === commandIndex }"
                @mouseenter="commandIndex = idx"
                @click="runCommand(r)"
              >
                <span class="cmdk-item-icon"><el-icon><component :is="r.icon" /></el-icon></span>
                <span class="cmdk-item-title">{{ $t(r.title) }}</span>
                <span class="cmdk-item-group">{{ $t(r.group) }}</span>
                <span v-if="idx === commandIndex" class="cmdk-enter">↵</span>
              </button>
            </div>
            <div v-else class="cmdk-empty">
              <el-icon :size="22"><Search /></el-icon>
              <p>{{ $t('没有找到与「{query}」匹配的功能', { query: commandQuery }) }}</p>
            </div>
            <div class="cmdk-foot">
              <span><kbd>↑</kbd><kbd>↓</kbd> {{ $t('选择') }}</span>
              <span><kbd>↵</kbd> {{ $t('打开') }}</span>
              <span><kbd>ESC</kbd> {{ $t('关闭') }}</span>
              <span class="cmdk-foot-count">{{ $t('共 {n} 项功能', { n: commandResults.length }) }}</span>
            </div>
          </div>
        </div>
      </Transition>
    </Teleport>
  </el-container>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessageBox, ElNotification } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useThemeStore } from '@/stores/theme'
import { usePermissionStore } from '@/stores/permission'
import { useAiChatStore } from '@/stores/aiChat'
import { useSettingsStore } from '@/stores/settings'
import { NOTICE_TYPE_LABEL, useNotificationStore } from '@/stores/notification'
import { wsService } from '@/utils/websocket'
import { APP_VERSION } from '@/utils/appMeta'
import { getDeviceStatus, toList } from '@/api/dashboard'
import { Bell, Close, Cpu, User, Sunny, Moon, ArrowDown, ArrowRight, Setting, SwitchButton, DArrowLeft, DArrowRight, Search } from '@element-plus/icons-vue'

const route = useRoute()
const router = useRouter()
const { t } = useI18n()
const userStore = useUserStore()
const themeStore = useThemeStore()
const permissionStore = usePermissionStore()
const aiChatStore = useAiChatStore()
const settingsStore = useSettingsStore()
const noticeStore = useNotificationStore()

const appVersion = APP_VERSION

/* ===== 侧边栏状态：折叠 / 分组折叠持久化 ===== */
const COLLAPSE_KEY = 'mes-sidebar-collapsed'
const GROUPS_KEY = 'mes-sidebar-groups'
const isCollapse = ref(localStorage.getItem(COLLAPSE_KEY) === '1')

const readCollapsedGroups = (): Record<string, boolean> => {
  try {
    const raw = localStorage.getItem(GROUPS_KEY)
    const parsed = raw ? JSON.parse(raw) : null
    return parsed && typeof parsed === 'object' ? parsed : {}
  } catch {
    return {}
  }
}
const collapsedGroups = ref<Record<string, boolean>>(readCollapsedGroups())
const persistCollapsedGroups = () => {
  try {
    localStorage.setItem(GROUPS_KEY, JSON.stringify(collapsedGroups.value))
  } catch {
    /* ignore */
  }
}
const isGroupCollapsed = (title: string) => Boolean(collapsedGroups.value[title])
const setGroupCollapsed = (title: string, collapsed: boolean) => {
  const next = { ...collapsedGroups.value }
  if (collapsed) next[title] = true
  else delete next[title]
  collapsedGroups.value = next
  persistCollapsedGroups()
}
const toggleGroup = (title: string) => setGroupCollapsed(title, !isGroupCollapsed(title))

const toggleCollapse = () => {
  isCollapse.value = !isCollapse.value
  try {
    localStorage.setItem(COLLAPSE_KEY, isCollapse.value ? '1' : '0')
  } catch {
    /* ignore */
  }
}

/* ===== 命令面板（Ctrl/Cmd + K 快速搜索功能） ===== */
const commandOpen = ref(false)
const commandQuery = ref('')
const commandIndex = ref(0)
const commandInputRef = ref<HTMLInputElement | null>(null)
const hotkeyLabel = computed(() => {
  const platform = typeof navigator !== 'undefined' ? navigator.platform : ''
  return /Mac|iPhone|iPad/i.test(platform) ? '⌘ K' : 'Ctrl K'
})

const tabs = ref<{ path: string; label: string; group: string }[]>([])
const tabScrollRef = ref<HTMLElement>()

const ROLE_LABELS: Record<string, string> = {
  ADMIN: '系统管理员',
  MANAGER: '生产主管',
  USER: '生产员工',
  QC: '质检员',
  ENGINEER: '设备工程师',
}
const userInitial = computed(() => String(userStore.userInfo?.username || 'A').slice(0, 1).toUpperCase())
const roleLabel = computed(() => {
  const role = userStore.userInfo?.role
  return role ? t(ROLE_LABELS[role] || role) : t('成员')
})

/** 品牌 logo：public/logo.png 存在则显示，加载失败回退内置图标 */
const logoOk = ref(true)

interface MI { path: string; title: string; icon: string; badge?: string; perm?: string }
interface MG { title: string; icon: string; items: MI[] }

const menuGroups = computed<MG[]>(() => [
  { title: '生产监控', icon: 'Odometer', items: [
    { path: '/dashboard', title: '工作台', icon: 'Odometer' },
    { path: '/device', title: '设备监控', icon: 'Monitor', perm: 'device:view' },
    { path: '/alarm', title: '报警中心', icon: 'Warning', perm: 'device:view' },
    { path: '/ai-assistant', title: 'AI 生产助理', icon: 'MagicStick', perm: 'dashboard' },
    { path: '/knowledge-base', title: '知识库管理', icon: 'Reading', perm: 'dashboard' },
    { path: '/maintenance', title: '预测性维护', icon: 'Tools', perm: 'workorder:view' },
    { path: '/exceptions', title: '异常分级', icon: 'Bell', perm: 'device:view' },
  ]},
  { title: '生产管理', icon: 'Document', items: [
    { path: '/workorder', title: '工单管理', icon: 'Document', perm: 'workorder:view' },
    { path: '/operator', title: '操作员模式', icon: 'Cellphone', perm: 'workorder:view' },
    { path: '/planning-board', title: '生产调度看板', icon: 'Calendar', perm: 'planning:view' },
    { path: '/scenario-workbench', title: '方案工作台', icon: 'DataBoard', perm: 'planning:view' },
    { path: '/dispatch', title: '下发中心', icon: 'Promotion', perm: 'planning:view' },
    { path: '/plant-twin', title: '整厂孪生', icon: 'OfficeBuilding', perm: 'planning:view' },
    { path: '/process', title: '工艺管理', icon: 'Setting', perm: 'process:view' },
    { path: '/quality', title: '质量管理', icon: 'CircleCheck', perm: 'quality:view' },
    { path: '/report', title: '生产报表', icon: 'DataAnalysis', perm: 'report:view' },
  ]},
  { title: '基础数据', icon: 'Grid', items: [
    { path: '/production-line', title: '生产线', icon: 'Connection', perm: 'basic:view' },
    { path: '/workstation', title: '工位管理', icon: 'Location', perm: 'basic:view' },
    { path: '/work-calendar', title: '班次与日历', icon: 'Calendar', perm: 'basic:view' },
    { path: '/material', title: '物料管理', icon: 'Box', perm: 'basic:view' },
    { path: '/inventory', title: '库存中心', icon: 'Goods', perm: 'inventory:view' },
    { path: '/bom', title: 'BOM管理', icon: 'List', perm: 'basic:view' },
  ]},
  { title: '系统管理', icon: 'Setting', items: [
    { path: '/role', title: '角色管理', icon: 'Key', perm: 'role:manage' },
    { path: '/user', title: '用户管理', icon: 'UserFilled', perm: 'user:manage' },
    { path: '/menu', title: '菜单管理', icon: 'Menu', perm: 'role:manage' },
    { path: '/permission', title: '权限管理', icon: 'Lock', perm: 'permission:manage' },
    { path: '/api-token', title: 'API 令牌', icon: 'Key', perm: 'user:manage' },
    { path: '/audit-log', title: '审计日志', icon: 'Tickets', perm: 'user:manage' },
    { path: '/webhook', title: 'Webhook 订阅', icon: 'Connection', perm: 'user:manage' },
    { path: '/api-docs', title: 'API 文档', icon: 'Document' },
    { path: '/settings', title: '系统设置', icon: 'Setting' },
    { path: '/profile', title: '个人中心', icon: 'User' },
  ]},
])

/**
 * 按当前用户权限过滤后的可见菜单（无权限码要求的菜单始终可见）
 */
const visibleMenuGroups = computed<MG[]>(() =>
  menuGroups.value
    .map(g => ({ ...g, items: g.items.filter(i => !i.perm || permissionStore.hasPermission(i.perm)) }))
    .filter(g => g.items.length > 0)
)

const pageMap = computed(() => {
  const m: Record<string, { title: string; group: string }> = {}
  for (const g of menuGroups.value)
    for (const i of g.items) m[i.path] = { title: i.title, group: g.title }
  return m
})

const pageGroup = computed(() => pageMap.value[route.path]?.group || '')
const currentTabLabel = computed(() => pageMap.value[route.path]?.title || route.path.slice(1) || '首页')

const navigateTo = (path: string) => {
  commandOpen.value = false
  if (route.path !== path) router.push(path)
}

interface CommandEntry extends MI {
  group: string
}
const commandItems = computed<CommandEntry[]>(() =>
  visibleMenuGroups.value.flatMap((g) => g.items.map((i) => ({ ...i, group: g.title })))
)
const commandResults = computed<CommandEntry[]>(() => {
  const q = commandQuery.value.trim().toLowerCase()
  if (!q) return commandItems.value
  return commandItems.value.filter((i) => {
    const hay = `${i.title} ${t(i.title)} ${i.group} ${t(i.group)} ${i.path}`.toLowerCase()
    return hay.includes(q)
  })
})

watch(commandQuery, () => {
  commandIndex.value = 0
})

const openCommand = async () => {
  commandQuery.value = ''
  commandIndex.value = 0
  commandOpen.value = true
  await nextTick()
  commandInputRef.value?.focus()
}
const closeCommand = () => {
  commandOpen.value = false
}
const moveCommand = (delta: number) => {
  const len = commandResults.value.length
  if (!len) return
  commandIndex.value = (commandIndex.value + delta + len) % len
  nextTick(() => {
    const active = document.querySelector('.cmdk-item.active') as HTMLElement | null
    active?.scrollIntoView({ block: 'nearest' })
  })
}
const runCommand = (item: CommandEntry) => {
  navigateTo(item.path)
}
const runActiveCommand = () => {
  const item = commandResults.value[commandIndex.value]
  if (item) runCommand(item)
}
const handleGlobalKeydown = (e: KeyboardEvent) => {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    if (commandOpen.value) closeCommand()
    else openCommand()
    return
  }
  if (e.key === 'Escape' && commandOpen.value) {
    e.preventDefault()
    closeCommand()
  }
}

const switchTab = (tab: { path: string }) => router.push(tab.path)

const closeTab = (tab: { path: string }) => {
  if (tabs.value.length <= 1) return
  const idx = tabs.value.findIndex(t => t.path === tab.path)
  tabs.value = tabs.value.filter(t => t.path !== tab.path)
  if (route.path === tab.path && tabs.value.length) {
    router.push(tabs.value[Math.min(idx, tabs.value.length - 1)].path)
  }
}

const handleTabCommand = (cmd: string) => {
  if (cmd === 'closeOther') tabs.value = tabs.value.filter(t => t.path === route.path)
  else if (cmd === 'closeAll') { tabs.value = []; router.push('/dashboard') }
}

watch(() => route.path, (p) => {
  const info = pageMap.value[p]
  if (!info) return
  if (!tabs.value.some(t => t.path === p)) {
    tabs.value.push({ path: p, label: info.title, group: info.group })
  }
  // 当前页面所在分组若被折叠则自动展开，避免当前页隐藏
  if (collapsedGroups.value[info.group]) {
    setGroupCollapsed(info.group, false)
  }
  setTimeout(() => {
    const el = tabScrollRef.value?.querySelector('.tab-item.active') as HTMLElement
    el?.scrollIntoView({ behavior: 'smooth', block: 'nearest', inline: 'nearest' })
  }, 50)
}, { immediate: true })

/* ===== 通知中心与全局设备监控 ===== */
const noticeTime = (ts: number) => {
  const diff = Date.now() - ts
  if (diff < 60_000) return t('刚刚')
  if (diff < 3_600_000) return t('{n} 分钟前', { n: Math.floor(diff / 60_000) })
  const d = new Date(ts)
  const hm = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  if (d.toDateString() === new Date().toDateString()) return hm
  return `${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ${hm}`
}

let devicePollTimer: number | null = null
let globalWsUnsubscribe: (() => void) | null = null

const deviceAlertState = new Map<string, string>()
let deviceAlertBaselineReady = false

/**
 * 根据设备状态 / 心跳 / 温度触发通知（受「设备告警通知」开关控制）。
 * 仅在异常状态发生「变化」时通知，避免每次轮询/刷新重复刷屏；
 * 首次采集仅建立基线，不补发历史告警。
 */
const checkDevicesForNotice = (raw: any) => {
  const s = settingsStore.settings
  if (!s.deviceAlarmNotify) return
  const list = Array.isArray(raw) ? raw : toList<any>(raw)
  if (!list.length) return
  const now = Date.now()
  const timeoutMs = Math.max(10, Number(s.heartbeatTimeout) || 60) * 1000
  const tempLimit = Number(s.tempThreshold) || 70
  const issues: { title: string; message: string; tone: 'warning' | 'error' }[] = []
  const seen = new Set<string>()

  list.forEach((d: any) => {
    const code = d.deviceCode || d.code || d.deviceId || d.id
    if (!code) return
    const key = String(code)
    seen.add(key)
    const name = d.deviceName || d.name || key
    const status = String(d.status || '').toUpperCase()
    const hb = d.lastHeartbeat || d.heartbeatTime || d.updateTime
    const hbTime = hb ? new Date(hb).getTime() : NaN
    const offline = status === 'OFFLINE'
    const overdue = !offline && Number.isFinite(hbTime) && now - hbTime > timeoutMs
    const temp = Number(d.temperature)
    const tempOver = Number.isFinite(temp) && temp > tempLimit

    const sigParts: string[] = []
    if (offline) sigParts.push('offline')
    else if (overdue) sigParts.push('heartbeat')
    if (tempOver) sigParts.push('temp')
    const sig = sigParts.join('+')

    const prev = deviceAlertState.get(key) ?? ''
    if (sig) deviceAlertState.set(key, sig)
    else deviceAlertState.delete(key)

    if (!deviceAlertBaselineReady) return
    if (!sig || sig === prev) return

    if (offline) {
      issues.push({ title: t('设备离线'), message: t('{name}（{code}）已离线，请检查设备连接', { name, code: key }), tone: 'warning' })
    } else if (overdue) {
      issues.push({
        title: t('设备心跳超时'),
        message: t('{name}（{code}）已超过 {timeout} 秒未上报心跳', { name, code: key, timeout: s.heartbeatTimeout }),
        tone: 'error'
      })
    }
    if (tempOver) {
      issues.push({
        title: t('设备温度超限'),
        message: t('{name}（{code}）当前温度 {temp}°C，超过阈值 {limit}°C', { name, code: key, temp: temp.toFixed(1), limit: tempLimit }),
        tone: 'error'
      })
    }
  })

  // 清理已不存在的设备
  for (const key of [...deviceAlertState.keys()]) {
    if (!seen.has(key)) deviceAlertState.delete(key)
  }

  if (!deviceAlertBaselineReady) {
    deviceAlertBaselineReady = true
    return
  }
  if (!issues.length) return

  if (issues.length === 1) {
    noticeStore.notifyDevice(issues[0].title, issues[0].message, { toast: true, tone: issues[0].tone })
    return
  }
  issues.forEach((it) => noticeStore.notifyDevice(it.title, it.message, { toast: false, tone: it.tone }))
  try {
    ElNotification({
      title: t('设备告警'),
      message: t('检测到 {n} 条设备异常，请在右上角通知中心查看详情', { n: issues.length }),
      type: 'warning',
      duration: 4800,
      position: 'bottom-right',
      customClass: 'mes-notice-toast'
    })
  } catch {
    /* ignore */
  }
}

const fetchDevicesForNotice = async () => {
  if (!settingsStore.settings.deviceAlarmNotify) return
  try {
    const res: any = await getDeviceStatus()
    checkDevicesForNotice(res?.data ?? res)
  } catch {
    /* 静默失败，通知轮询不打扰用户 */
  }
}

const setupGlobalWs = () => {
  if (globalWsUnsubscribe) {
    globalWsUnsubscribe()
    globalWsUnsubscribe = null
  }
  if (!settingsStore.settings.wsPush) return
  globalWsUnsubscribe = wsService.subscribe((data: any) => {
    if (data?.devices) checkDevicesForNotice(data.devices)
  })
}

const setupDevicePolling = () => {
  if (devicePollTimer) {
    clearInterval(devicePollTimer)
    devicePollTimer = null
  }
  const sec = Number(settingsStore.settings.autoRefresh)
  if (settingsStore.settings.deviceAlarmNotify && sec > 0) {
    devicePollTimer = window.setInterval(fetchDevicesForNotice, Math.max(sec, 15) * 1000)
  }
}

watch(
  () => [
    settingsStore.settings.wsPush,
    settingsStore.settings.deviceAlarmNotify,
    settingsStore.settings.autoRefresh,
    settingsStore.settings.heartbeatTimeout,
    settingsStore.settings.tempThreshold,
  ],
  () => {
    setupGlobalWs()
    setupDevicePolling()
  },
)

onMounted(async () => {
  window.addEventListener('keydown', handleGlobalKeydown)
  await settingsStore.loadSettings()
  noticeStore.hydrate()
  noticeStore.cleanupExpired()
  await userStore.getUserInfo()
  await permissionStore.loadCurrentPermissions()
  permissionStore.loadMenus()

  setupGlobalWs()
  setupDevicePolling()

  // 每日一次系统公告（受「系统公告」通知开关控制）
  const today = new Date().toISOString().slice(0, 10)
  const key = `mes-system-announce-${today}`
  if (settingsStore.settings.systemNotify && !localStorage.getItem(key)) {
    const ok = noticeStore.push(
      'system',
      t('系统公告'),
      t('Virtual Path MES v{version} 已就绪，系统与设备消息可在右上角通知中心查看。', { version: APP_VERSION }),
      { toast: false, dedupeKey: key, dedupeWindow: 12 * 3600 * 1000 },
    )
    if (ok) localStorage.setItem(key, '1')
  }
})

onUnmounted(() => {
  window.removeEventListener('keydown', handleGlobalKeydown)
  if (devicePollTimer) clearInterval(devicePollTimer)
  if (globalWsUnsubscribe) {
    globalWsUnsubscribe()
    globalWsUnsubscribe = null
  }
})

const handleCommand = (cmd: string) => {
  if (cmd === 'profile') router.push('/profile')
  else if (cmd === 'settings') router.push('/settings')
  else if (cmd === 'logout') {
    ElMessageBox.confirm(t('确定退出登录?'), t('提示'), {
      type: 'warning',
      confirmButtonText: t('确定'),
      cancelButtonText: t('取消'),
    })
      .then(async () => {
        wsService.disconnect()
        aiChatStore.reset()
        noticeStore.reset()
        await userStore.logout()
        permissionStore.reset()
        router.push('/login')
      }).catch(() => {})
  }
}
</script>

<style scoped>
.layout-root {
  width: 100%;
  height: 100vh;
  background-color: var(--bg-app);
  background-image: var(--layout-ambient);
  position: relative;
  overflow: hidden;
}

/* ===== SIDEBAR ===== */
.sidebar {
  position: relative;
  z-index: 10;
  background: var(--bg-sidebar);
  border-right: 1px solid var(--border-light);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  flex-shrink: 0;
  transition: width 0.22s var(--ease-out, cubic-bezier(0.4, 0, 0.2, 1));
}
.sidebar:not(.collapsed) { width: 224px; }
.sidebar.collapsed { width: 64px; }

.sidebar-header {
  height: 50px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 12px 0 14px;
  flex-shrink: 0;
  border-bottom: 1px solid var(--border-light);
  background: transparent;
  position: relative;
}
.brand-logo { display: flex; align-items: center; gap: 10px; min-width: 0; overflow: hidden; }
.brand-mark {
  width: 30px; height: 30px;
  display: flex; align-items: center; justify-content: center;
  border-radius: 8px; flex-shrink: 0; overflow: hidden;
  background: transparent;
}
.brand-mark .el-icon { color: var(--accent); }
.brand-img { width: 100%; height: 100%; display: block; object-fit: cover; border-radius: 8px; }
.brand-info { display: flex; flex-direction: column; gap: 3px; overflow: hidden; white-space: nowrap; }
.brand-kicker {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 8.5px;
  font-weight: 600;
  letter-spacing: 1.6px;
  line-height: 1;
  color: var(--text-muted);
}
.brand-kicker i {
  width: 5px;
  height: 5px;
  background: var(--accent);
  flex-shrink: 0;
  border-radius: 1px;
}
.brand-title {
  display: flex;
  align-items: baseline;
  gap: 5px;
  font-size: 19px;
  font-weight: 800;
  letter-spacing: 1px;
  line-height: 1.05;
  color: var(--text-primary);
}
.brand-sub {
  font-size: 9px;
  color: var(--text-muted);
  font-weight: 500;
  letter-spacing: 0.2px;
}
.collapse-btn {
  width: 26px; height: 26px;
  display: flex; align-items: center; justify-content: center;
  background: transparent; border: 1px solid transparent; border-radius: 7px;
  color: var(--text-tertiary); cursor: pointer; flex-shrink: 0;
  transition: background 0.15s ease, color 0.15s ease, border-color 0.15s ease;
}
.collapse-btn:hover {
  background: var(--bg-hover);
  border-color: var(--border-light);
  color: var(--text-primary);
}

/* collapsed sidebar */
.sidebar.collapsed .sidebar-header {
  justify-content: center; padding: 0 8px; position: relative;
}
.sidebar.collapsed .collapse-btn {
  position: absolute; top: 12px; right: -13px;
  width: 24px; height: 24px;
  background: var(--bg-card);
  box-shadow: var(--shadow-sm);
  border-color: var(--border-color);
  z-index: 12;
  opacity: 0.75;
}
.sidebar.collapsed:hover .collapse-btn,
.sidebar.collapsed .collapse-btn:focus-visible { opacity: 1; }
.sidebar.collapsed .brand-logo { justify-content: center; }
.sidebar.collapsed { overflow: visible; }

/* ===== 搜索入口 ===== */
.sidebar-search-wrap { padding: 8px 10px 4px; flex-shrink: 0; }
.sidebar.collapsed .sidebar-search-wrap { display: flex; justify-content: center; }
.search-trigger {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  height: 30px;
  padding: 0 7px 0 10px;
  border-radius: 8px;
  border: 1px solid var(--border-light);
  background: var(--bg-input);
  color: var(--text-tertiary);
  font: inherit;
  font-size: 12px;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.15s ease, color 0.15s ease, background 0.15s ease;
}
.search-trigger:hover {
  border-color: var(--border-color);
  color: var(--text-secondary);
  background: var(--bg-hover);
}
.search-trigger .el-icon { font-size: 14px; flex-shrink: 0; }
.search-trigger span {
  flex: 1;
  min-width: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.search-trigger kbd {
  font-family: inherit;
  font-size: 9.5px;
  font-weight: 600;
  color: var(--text-muted);
  padding: 1px 5px;
  border-radius: 5px;
  border: 1px solid var(--border-light);
  background: var(--bg-card);
  line-height: 1.4;
  flex-shrink: 0;
}
.search-trigger--icon {
  width: 36px;
  height: 36px;
  padding: 0;
  justify-content: center;
}
.search-trigger--icon .el-icon { font-size: 16px; }

/* ===== 分组导航 ===== */
.menu-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  padding: 2px 10px 10px;
  scrollbar-width: thin;
}
.nav-group { display: flex; flex-direction: column; }
.nav-group + .nav-group { margin-top: 6px; }
.nav-group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  padding: 5px 8px 3px;
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  font: inherit;
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.6px;
  border-radius: 6px;
  cursor: pointer;
  transition: color 0.15s ease;
}
.nav-group-head:hover { color: var(--text-secondary); }
.nav-group-label { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.nav-group-chevron {
  font-size: 11px;
  color: var(--text-muted);
  flex-shrink: 0;
  opacity: 0.7;
  transition: transform 0.18s ease, opacity 0.15s ease;
}
.nav-group-head:hover .nav-group-chevron { opacity: 1; }
.nav-group-chevron.collapsed { transform: rotate(-90deg); }
.nav-items { display: flex; flex-direction: column; gap: 1px; }
.nav-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 9px;
  width: 100%;
  height: 32px;
  padding: 0 9px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  font-weight: 450;
  text-align: left;
  white-space: nowrap;
  cursor: pointer;
  transition: background 0.12s ease, color 0.12s ease, border-color 0.12s ease;
}
.nav-item:hover { background: var(--bg-hover); color: var(--text-primary); }
.nav-item.active {
  background: var(--bg-hover);
  color: var(--text-primary);
  font-weight: 600;
  border-color: var(--border-light);
}
.nav-icon {
  font-size: 16px;
  color: var(--text-tertiary);
  flex-shrink: 0;
  transition: color 0.12s ease;
}
.nav-item:hover .nav-icon { color: var(--text-secondary); }
.nav-item.active .nav-icon { color: var(--accent); }
.nav-label {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  line-height: 1.2;
}
.nav-group-sep { height: 1px; margin: 6px 4px; background: var(--border-light); }

/* collapsed nav */
.sidebar.collapsed .menu-scroll {
  display: flex;
  flex-direction: column;
  align-items: center;
  overflow-x: visible;
}
.sidebar.collapsed .nav-group { align-items: center; width: 100%; }
.sidebar.collapsed .nav-items { align-items: center; width: 100%; gap: 4px; }
.sidebar.collapsed .nav-item {
  width: 40px;
  height: 38px;
  padding: 0;
  justify-content: center;
  border-radius: 10px;
}
.sidebar.collapsed .nav-icon { font-size: 17px; }
.sidebar.collapsed .nav-item.active {
  background: var(--accent-light);
  border-color: transparent;
}
.sidebar.collapsed .nav-item.active .nav-icon { color: var(--accent); }

/* 底部版本信息 */
.sidebar-footer {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 6px 2px 7px;
  margin: 0 8px;
  border-top: 1px solid var(--border-light);
  font-size: 9.5px;
  color: var(--text-muted);
  flex-shrink: 0;
  letter-spacing: 0;
  white-space: nowrap;
  overflow: hidden;
}
.sf-ver { color: var(--text-secondary); font-weight: 600; }
.sf-dot { opacity: .5; }

/* 紧凑模式下的侧边栏密度（系统设置 → 紧凑模式） */
:global(html.compact-mode) .sidebar:not(.collapsed) { width: 204px; }
:global(html.compact-mode) .sidebar-header { height: 48px; }
:global(html.compact-mode) .sidebar-search-wrap { padding: 8px 10px 2px; }
:global(html.compact-mode) .nav-item { height: 30px; font-size: 12.5px; }
:global(html.compact-mode) .nav-group + .nav-group { margin-top: 4px; }
:global(html.compact-mode) .nav-group-head { padding: 4px 8px 2px; }

.fade-slide-enter-active, .fade-slide-leave-active { transition: all .15s ease; }
.fade-slide-enter-from, .fade-slide-leave-to { opacity: 0; }

/* ===== MAIN ===== */
.main-area { position: relative; z-index: 1; display: flex; flex-direction: column; overflow: hidden; }
.topbar {
  height: 48px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 22px;
  background: var(--bg-header);
  border-bottom: 1px solid var(--border-color);
  flex-shrink: 0;
  position: relative;
  z-index: 6;
}
.topbar-left { display: flex; align-items: center; gap: 7px; min-width: 0; }
.breadcrumb-parent { font-size: 12.5px; color: var(--text-tertiary); font-weight: 500; letter-spacing: .2px; }
.breadcrumb-sep { font-size: 11px; color: var(--text-muted); opacity: .75; }
.breadcrumb-current { font-size: 14.5px; color: var(--text-primary); font-weight: 700; letter-spacing: .2px; }
.topbar-right { display: flex; align-items: center; gap: 8px; }
.topbar-btn {
  width: 32px; height: 32px;
  display: flex; align-items: center; justify-content: center;
  background: transparent; border: 1px solid transparent; border-radius: 10px;
  color: var(--text-secondary); cursor: pointer; font-size: 15px;
  transition: background .18s ease, color .18s ease, border-color .18s ease, transform .18s ease;
}
.topbar-btn:hover {
  background: var(--bg-hover);
  border-color: var(--border-color);
  color: var(--text-primary);
}
.notice-btn { position: relative; }
.notice-badge :deep(.el-badge__content) {
  top: 3px;
  right: 6px;
  height: 15px;
  min-width: 15px;
  padding: 0 4px;
  line-height: 15px;
  font-size: 10px;
  font-weight: 700;
  border: none;
  background: var(--accent);
  color: #fff;
}
.user-card {
  display: flex; align-items: center; gap: 8px;
  padding: 4px 12px 4px 5px;
  border-radius: 999px;
  border: 1px solid var(--border-light);
  background: var(--surface-highlight, transparent), var(--bg-card);
  cursor: pointer;
  transition: border-color .18s ease, box-shadow .18s ease, transform .18s ease;
  outline: none;
}
.user-card:hover {
  border-color: var(--border-color);
  box-shadow: var(--shadow-sm);
}
.user-avatar-small {
  width: 28px; height: 28px;
  display: flex; align-items: center; justify-content: center;
  background: var(--bg-hover);
  border: 1px solid var(--border-color);
  border-radius: 50%;
  color: var(--text-primary);
  font-size: 12px; font-weight: 700;
  flex-shrink: 0;
}
.user-meta { display: flex; flex-direction: column; gap: 1px; line-height: 1.15; }
.user-name { font-size: 12.5px; color: var(--text-primary); font-weight: 600; }
.user-role { font-size: 10px; color: var(--text-tertiary); letter-spacing: .2px; }

.tabbar {
  display: flex; align-items: center;
  height: 34px; padding: 0 16px;
  background: var(--bg-header);
  border-bottom: 1px solid var(--border-light);
  flex-shrink: 0;
  position: relative;
  z-index: 5;
}
.tab-scroll { flex: 1; display: flex; align-items: center; gap: 4px; overflow-x: auto; scrollbar-width: none; }
.tab-scroll::-webkit-scrollbar { display: none; }
.tab-item {
  display: flex; align-items: center; gap: 6px;
  padding: 4px 11px;
  font-size: 12.5px; color: var(--text-tertiary);
  cursor: pointer; border-radius: 9px;
  border: 1px solid transparent;
  white-space: nowrap; user-select: none;
  transition: background .16s ease, color .16s ease, border-color .16s ease;
}
.tab-item:hover { background: var(--bg-hover); color: var(--text-primary); }
.tab-item.active {
  background: var(--bg-hover);
  color: var(--text-primary);
  font-weight: 600;
  border-color: var(--border-color);
}
.tab-dot { width: 5px; height: 5px; border-radius: 50%; background: var(--border-color); flex-shrink: 0; transition: all .18s ease; }
.tab-dot.on { background: var(--accent); }
.tab-close {
  display: flex; align-items: center; justify-content: center;
  width: 16px; height: 16px; margin-right: -4px;
  font-size: 9px; opacity: 0; border-radius: 5px; padding: 1px;
  transition: all .15s ease;
}
.tab-item:hover .tab-close { opacity: 0.45; }
.tab-item .tab-close:hover { opacity: 1; background: var(--danger-light); color: var(--danger); }
.tab-dropdown { flex-shrink: 0; padding-left: 4px; margin-left: 2px; }

.content-area {
  background: transparent;
  padding: 20px;
  overflow-y: auto;
  overflow-x: hidden;
  font-size: 14px;
  scroll-behavior: smooth;
}
.page-fade-enter-active { transition: opacity .22s ease, transform .24s var(--ease-out, cubic-bezier(0.22, 1, 0.36, 1)); }
.page-fade-leave-active { transition: opacity .12s ease; }
.page-fade-enter-from { opacity: 0; transform: translateY(6px); }
.page-fade-leave-to { opacity: 0; }
</style>

<style>
.dd-menu { background: var(--bg-card) !important; border: 1px solid var(--border-color) !important; border-radius: 8px !important; padding: 4px !important; min-width: 130px; }
.dd-menu .el-dropdown-menu__item { color: var(--text-secondary) !important; border-radius: 6px !important; padding: 6px 12px !important; font-size: 13px; }
.dd-menu .el-dropdown-menu__item:hover { background: var(--bg-hover) !important; color: var(--text-primary) !important; }
.dd-menu .el-dropdown-menu__item .el-icon { margin-right: 6px; font-size: 14px; }

/* ===== 通知中心浮层（teleport 到 body，需全局样式） ===== */
.el-popover.mes-notice-popover {
  padding: 0 !important;
  border-radius: 14px !important;
  overflow: hidden;
  background: var(--bg-card) !important;
  border: 1px solid var(--border-color) !important;
  box-shadow: var(--shadow-lg) !important;
}
.mes-notice-popover .notice-panel { display: flex; flex-direction: column; max-height: 440px; }
.mes-notice-popover .notice-head {
  display: flex; align-items: center; justify-content: space-between; gap: 10px;
  padding: 12px 14px; border-bottom: 1px solid var(--border-light);
  flex-shrink: 0;
}
.mes-notice-popover .notice-head-title {
  display: flex; align-items: center; gap: 8px;
  font-size: 13.5px; font-weight: 700; color: var(--text-primary);
}
.mes-notice-popover .notice-unread {
  font-size: 11px; font-weight: 600; color: var(--accent);
  background: var(--accent-light); padding: 2px 7px; border-radius: 999px;
}
.mes-notice-popover .notice-head-actions { display: flex; align-items: center; gap: 4px; }
.mes-notice-popover .notice-head-actions button {
  border: none; background: transparent; color: var(--text-tertiary);
  font-size: 11.5px; cursor: pointer; padding: 4px 6px; border-radius: 6px;
  transition: background .15s ease, color .15s ease;
}
.mes-notice-popover .notice-head-actions button:hover:not(:disabled) { background: var(--bg-hover); color: var(--text-primary); }
.mes-notice-popover .notice-head-actions button:disabled { opacity: .4; cursor: not-allowed; }
.mes-notice-popover .notice-empty {
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 8px;
  padding: 36px 16px; color: var(--text-muted); font-size: 12.5px;
}
.mes-notice-popover .notice-list { overflow-y: auto; padding: 6px; display: flex; flex-direction: column; gap: 2px; }
.mes-notice-popover .notice-item {
  display: flex; gap: 10px; padding: 10px 10px; border-radius: 10px;
  cursor: pointer; transition: background .15s ease; align-items: flex-start;
}
.mes-notice-popover .notice-item:hover { background: var(--bg-hover); }
.mes-notice-popover .notice-item.unread { background: rgba(59, 130, 246, 0.055); }
.mes-notice-popover .notice-dot {
  width: 7px; height: 7px; border-radius: 50%; margin-top: 5px; flex-shrink: 0;
  background: var(--text-muted);
}
.mes-notice-popover .notice-item.unread .notice-dot { background: var(--accent); }
.mes-notice-popover .notice-item.device .notice-dot { background: var(--warning); }
.mes-notice-popover .notice-item.device.unread { background: rgba(245, 158, 11, 0.07); }
.mes-notice-popover .notice-item.quality .notice-dot { background: var(--danger); }
.mes-notice-popover .notice-item.quality.unread { background: rgba(239, 68, 68, 0.07); }
.mes-notice-popover .notice-item.system .notice-dot { background: var(--info); }
.mes-notice-popover .notice-main { min-width: 0; flex: 1; display: flex; flex-direction: column; gap: 3px; }
.mes-notice-popover .notice-item-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.mes-notice-popover .notice-item-title { font-size: 12.5px; font-weight: 600; color: var(--text-primary); }
.mes-notice-popover .notice-item-time { font-size: 10.5px; color: var(--text-muted); flex-shrink: 0; }
.mes-notice-popover .notice-item-msg {
  font-size: 12px; color: var(--text-secondary); line-height: 1.55;
  word-break: break-word;
}
.mes-notice-popover .notice-item-meta { font-size: 10.5px; color: var(--text-muted); letter-spacing: .2px; }

/* ===== 功能搜索 / 命令面板（Ctrl/Cmd + K） ===== */
.cmdk-overlay {
  position: fixed;
  inset: 0;
  z-index: 3000;
  display: flex;
  justify-content: center;
  align-items: flex-start;
  padding: 12vh 16px 24px;
  background: rgba(0, 0, 0, 0.5);
}
.cmdk-panel {
  width: min(560px, 100%);
  max-height: 70vh;
  display: flex;
  flex-direction: column;
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  border-radius: 14px;
  box-shadow: var(--shadow-lg);
  overflow: hidden;
}
.cmdk-search {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 48px;
  padding: 0 14px;
  border-bottom: 1px solid var(--border-light);
  flex-shrink: 0;
}
.cmdk-search-icon { font-size: 16px; color: var(--text-tertiary); flex-shrink: 0; }
.cmdk-input {
  flex: 1;
  min-width: 0;
  height: 100%;
  border: none;
  outline: none;
  background: transparent;
  color: var(--text-primary);
  font: inherit;
  font-size: 14px;
}
.cmdk-input::placeholder { color: var(--text-muted); }
.cmdk-kbd,
.cmdk-foot kbd {
  font-family: inherit;
  font-size: 10px;
  font-weight: 600;
  color: var(--text-muted);
  padding: 1px 6px;
  border-radius: 5px;
  border: 1px solid var(--border-light);
  background: var(--bg-hover);
  line-height: 1.5;
}
.cmdk-list {
  overflow-y: auto;
  padding: 6px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.cmdk-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 8px 9px;
  border: 1px solid transparent;
  border-radius: 9px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: background 0.12s ease, border-color 0.12s ease, color 0.12s ease;
}
.cmdk-item.active {
  background: var(--bg-hover);
  border-color: var(--border-light);
  color: var(--text-primary);
}
.cmdk-item-icon {
  width: 26px;
  height: 26px;
  border-radius: 7px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  color: var(--text-tertiary);
  font-size: 14px;
  flex-shrink: 0;
}
.cmdk-item.active .cmdk-item-icon {
  color: var(--accent);
  border-color: rgba(59, 130, 246, 0.28);
  background: var(--accent-light);
}
.cmdk-item-title {
  flex: 1;
  min-width: 0;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cmdk-item.active .cmdk-item-title { font-weight: 600; }
.cmdk-item-group { font-size: 11px; color: var(--text-muted); flex-shrink: 0; white-space: nowrap; }
.cmdk-enter { font-size: 11px; color: var(--text-tertiary); flex-shrink: 0; }
.cmdk-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 36px 16px;
  color: var(--text-tertiary);
  font-size: 12.5px;
}
.cmdk-empty .el-icon { color: var(--text-muted); }
.cmdk-empty p { margin: 0; }
.cmdk-foot {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
  padding: 8px 14px;
  border-top: 1px solid var(--border-light);
  font-size: 10.5px;
  color: var(--text-muted);
  flex-shrink: 0;
}
.cmdk-foot span { display: inline-flex; align-items: center; gap: 4px; }
.cmdk-foot-count { margin-left: auto; color: var(--text-tertiary); }
.cmdk-fade-enter-active,
.cmdk-fade-leave-active { transition: opacity 0.14s ease; }
.cmdk-fade-enter-active .cmdk-panel,
.cmdk-fade-leave-active .cmdk-panel { transition: transform 0.14s ease, opacity 0.14s ease; }
.cmdk-fade-enter-from,
.cmdk-fade-leave-to { opacity: 0; }
.cmdk-fade-enter-from .cmdk-panel,
.cmdk-fade-leave-to .cmdk-panel { transform: translateY(-6px) scale(0.985); opacity: 0; }
</style>