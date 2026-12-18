<template>
  <el-container class="layout-root">
    <!-- ===== 左侧菜单 ===== -->
    <el-aside class="sidebar" :class="{ collapsed: isCollapse }">
      <div class="sidebar-header">
        <div class="brand-logo">
          <span class="brand-mark">
            <img v-if="logoOk" class="brand-img" src="/logo.png" alt="logo" @error="logoOk = false" />
            <el-icon v-else :size="20"><Cpu /></el-icon>
          </span>
          <transition name="fade-slide">
            <div v-show="!isCollapse" class="brand-info">
              <span class="brand-kicker"><i></i>VIRTUAL PATH</span>
              <span class="brand-title">MES<span class="brand-sub">制造执行系统</span></span>
            </div>
          </transition>
        </div>
        <button class="collapse-btn" @click="toggleCollapse">
          <el-icon :size="12"><DArrowLeft v-if="!isCollapse" /><DArrowRight v-else /></el-icon>
        </button>
      </div>

      <div class="menu-scroll">
        <el-menu
          :key="isCollapse ? 'collapsed' : 'expanded'"
          ref="menuRef"
          :default-active="activeMenu"
          :default-openeds="openedMenus"
          router
          :collapse="isCollapse"
          :collapse-transition="false"
          class="sidebar-menu"
          @open="onMenuOpen"
          @close="onMenuClose"
        >
          <template v-for="group in visibleMenuGroups" :key="group.title">
            <el-sub-menu v-if="!isCollapse" :index="group.title">
              <template #title>
                <el-icon><component :is="group.icon" /></el-icon>
                <span>{{ group.title }}</span>
              </template>
              <el-menu-item v-for="item in group.items" :key="item.path" :index="item.path">
                <el-icon><component :is="item.icon" /></el-icon>
                <span>{{ item.title }}</span>
              </el-menu-item>
            </el-sub-menu>
            <template v-else>
              <el-menu-item v-for="item in group.items" :key="item.path" :index="item.path">
                <el-icon><component :is="item.icon" /></el-icon>
              </el-menu-item>
            </template>
          </template>
        </el-menu>
      </div>

      <!-- 侧边栏底部版本信息 -->
      <div v-show="!isCollapse" class="sidebar-footer">
        <span class="sf-ver">MES v{{ appVersion }}</span>
        <span class="sf-dot">·</span>
        <span class="sf-copy">© 2026 Virtual Path MES</span>
      </div>
    </el-aside>

    <!-- ===== 主区域 ===== -->
    <el-container class="main-area">
      <!-- 顶部栏 -->
      <header class="topbar">
        <div class="topbar-left">
          <span class="breadcrumb-parent">{{ pageGroup }}</span>
          <el-icon class="breadcrumb-sep"><ArrowRight /></el-icon>
          <span class="breadcrumb-current">{{ currentTabLabel }}</span>
        </div>
        <div class="topbar-right">
          <el-tooltip :content="themeStore.isDark ? '切换亮色模式' : '切换暗色模式'" placement="bottom">
            <button class="topbar-btn" :aria-label="themeStore.isDark ? '切换亮色模式' : '切换暗色模式'" @click="themeStore.toggleTheme()">
              <el-icon><Sunny v-if="themeStore.isDark" /><Moon v-else /></el-icon>
            </button>
          </el-tooltip>
          <el-dropdown trigger="click" @command="handleCommand">
            <div class="user-card">
              <div class="user-avatar-small">{{ userInitial }}</div>
              <div class="user-meta">
                <span class="user-name">{{ userStore.userInfo?.username || '管理员' }}</span>
                <span class="user-role">{{ roleLabel }}</span>
              </div>
            </div>
            <template #dropdown>
              <el-dropdown-menu class="dd-menu">
                <el-dropdown-item command="profile"><el-icon><User /></el-icon>个人中心</el-dropdown-item>
                <el-dropdown-item command="settings"><el-icon><Setting /></el-icon>系统设置</el-dropdown-item>
                <el-dropdown-item divided command="logout"><el-icon><SwitchButton /></el-icon>退出登录</el-dropdown-item>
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
            <span class="tab-label">{{ tab.label }}</span>
            <span v-if="tabs.length > 1" class="tab-close" @click.stop="closeTab(tab)">
              <el-icon><Close /></el-icon>
            </span>
          </div>
        </div>
        <div class="tab-dropdown">
          <el-dropdown trigger="click" @command="handleTabCommand">
            <button class="topbar-btn" style="width:28px;height:28px">
              <el-icon><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu class="dd-menu">
                <el-dropdown-item command="closeOther">关闭其他</el-dropdown-item>
                <el-dropdown-item command="closeAll">关闭所有</el-dropdown-item>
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
  </el-container>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useThemeStore } from '@/stores/theme'
import { usePermissionStore } from '@/stores/permission'
import { useAiChatStore } from '@/stores/aiChat'
import { wsService } from '@/utils/websocket'
import { Close, Cpu, User, Sunny, Moon, ArrowDown, ArrowRight, Setting, SwitchButton, DArrowLeft, DArrowRight } from '@element-plus/icons-vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const themeStore = useThemeStore()
const permissionStore = usePermissionStore()
const aiChatStore = useAiChatStore()

const APP_VERSION = '1.0.51'
const appVersion = APP_VERSION
const isCollapse = ref(false)
const menuRef = ref()
const openedMenus = ref<string[]>(['生产监控', '生产管理', '基础数据', '系统管理'])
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
const roleLabel = computed(() => ROLE_LABELS[userStore.userInfo?.role] || userStore.userInfo?.role || '成员')

/** 品牌 logo：public/logo.png 存在则显示，加载失败回退内置图标 */
const logoOk = ref(true)

interface MI { path: string; title: string; icon: string; badge?: string; perm?: string }
interface MG { title: string; icon: string; items: MI[] }

const menuGroups = computed<MG[]>(() => [
  { title: '生产监控', icon: 'Odometer', items: [
    { path: '/dashboard', title: '工作台', icon: 'Odometer' },
    { path: '/device', title: '设备监控', icon: 'Monitor', perm: 'device:view' },
    { path: '/alarm', title: '报警中心', icon: 'Warning' },
    { path: '/ai-assistant', title: 'AI 生产助理', icon: 'MagicStick' },
  ]},
  { title: '生产管理', icon: 'Document', items: [
    { path: '/workorder', title: '工单管理', icon: 'Document', perm: 'workorder:view' },
    { path: '/planning-board', title: '生产调度看板', icon: 'Calendar', perm: 'planning:view' },
    { path: '/process', title: '工艺管理', icon: 'Setting', perm: 'process:view' },
    { path: '/quality', title: '质量管理', icon: 'CircleCheck', perm: 'quality:view' },
    { path: '/report', title: '生产报表', icon: 'DataAnalysis', perm: 'report:view' },
  ]},
  { title: '基础数据', icon: 'Grid', items: [
    { path: '/production-line', title: '生产线', icon: 'Connection' },
    { path: '/workstation', title: '工位管理', icon: 'Location' },
    { path: '/material', title: '物料管理', icon: 'Box' },
    { path: '/bom', title: 'BOM管理', icon: 'List' },
  ]},
  { title: '系统管理', icon: 'Setting', items: [
    { path: '/role', title: '角色管理', icon: 'Key', perm: 'role:manage' },
    { path: '/user', title: '用户管理', icon: 'UserFilled', perm: 'user:manage' },
    { path: '/menu', title: '菜单管理', icon: 'Menu', perm: 'role:manage' },
    { path: '/permission', title: '权限管理', icon: 'Lock', perm: 'permission:manage' },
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

const activeMenu = computed(() => route.path)
const pageGroup = computed(() => pageMap.value[route.path]?.group || '')
const currentTabLabel = computed(() => pageMap.value[route.path]?.title || route.path.slice(1) || '首页')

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
  setTimeout(() => {
    const el = tabScrollRef.value?.querySelector('.tab-item.active') as HTMLElement
    el?.scrollIntoView({ behavior: 'smooth', block: 'nearest', inline: 'nearest' })
  }, 50)
}, { immediate: true })

const toggleCollapse = () => {
  isCollapse.value = !isCollapse.value
  // 展开时重新打开子菜单
  if (!isCollapse.value) {
    nextTick(() => {
      // 用 setTimeout 确保 DOM 更新完成
      setTimeout(() => {
        openedMenus.value.forEach((title) => {
          try {
            menuRef.value?.open(title)
          } catch {
            // 忽略错误
          }
        })
      }, 100)
    })
  }
}

const onMenuOpen = (idx: string) => {
  if (!openedMenus.value.includes(idx)) openedMenus.value.push(idx)
}

const onMenuClose = (idx: string) => {
  openedMenus.value = openedMenus.value.filter(i => i !== idx)
}

onMounted(async () => {
  await userStore.getUserInfo()
  await permissionStore.loadCurrentPermissions()
  permissionStore.loadMenus()
})

const handleCommand = (cmd: string) => {
  if (cmd === 'profile') router.push('/profile')
  else if (cmd === 'settings') router.push('/settings')
  else if (cmd === 'logout') {
    ElMessageBox.confirm('确定退出登录?', '提示', { type: 'warning' })
      .then(async () => {
        wsService.disconnect()
        aiChatStore.reset()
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
  border-right: 1px solid var(--border-color);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  flex-shrink: 0;
  transition: width 0.26s var(--ease-out, cubic-bezier(0.4, 0, 0.2, 1));
}
.sidebar:not(.collapsed) { width: 214px; }
.sidebar.collapsed { width: 64px; }

.sidebar-header {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 14px;
  flex-shrink: 0;
  border-bottom: 1px solid var(--border-light);
  background: transparent;
  position: relative;
}
.brand-logo { display: flex; align-items: center; gap: 10px; overflow: hidden; }
.brand-mark {
  width: 34px; height: 34px; display: flex; align-items: center; justify-content: center;
  background: transparent; border-radius: 9px; flex-shrink: 0;
  overflow: hidden;
}
.brand-mark .el-icon { color: var(--accent); }
.brand-img { width: 100%; height: 100%; display: block; object-fit: cover; border-radius: 9px; }
.brand-info { display: flex; flex-direction: column; gap: 3px; overflow: hidden; white-space: nowrap; }
.brand-kicker {
  display: flex; align-items: center; gap: 5px;
  font-size: 8.5px; font-weight: 600; letter-spacing: 1.6px; line-height: 1;
  color: var(--text-muted);
}
.brand-kicker i { width: 5px; height: 5px; background: #0A84FF; flex-shrink: 0; border-radius: 1px; }
.brand-title {
  display: flex; align-items: baseline; gap: 5px;
  font-size: 19px; font-weight: 800; letter-spacing: 1px; line-height: 1.05;
  color: var(--text-primary);
}
.brand-sub { font-size: 9px; color: var(--text-muted); font-weight: 500; letter-spacing: .2px; }
.collapse-btn {
  width: 26px; height: 26px;
  display: flex; align-items: center; justify-content: center;
  background: transparent; border: 1px solid var(--border-color); border-radius: 8px;
  color: var(--text-muted); cursor: pointer; transition: all .16s ease; flex-shrink: 0;
}
.collapse-btn:hover {
  background: var(--bg-hover);
  border-color: var(--border-color);
  color: var(--text-primary);
}

/* collapsed sidebar */
.sidebar.collapsed .sidebar-header {
  justify-content: center; padding: 0 8px; position: relative;
}
.sidebar.collapsed .collapse-btn {
  position: absolute; top: 15px; right: -14px;
  background: var(--bg-card);
  box-shadow: var(--shadow-sm);
  border-color: var(--border-color);
  z-index: 11;
}
.sidebar.collapsed .brand-logo { justify-content: center; }
.sidebar.collapsed { overflow: visible; }

.menu-scroll { flex: 1; overflow-y: auto; overflow-x: hidden; padding: 6px 0 4px; }
.sidebar-menu { background: transparent; border: none; }

/* Group titles */
:deep(.el-sub-menu__title) {
  height: 34px; line-height: 34px;
  color: var(--text-tertiary) !important;
  margin: 1px 10px;
  border-radius: 10px;
  font-size: 12.5px; padding-left: 12px !important;
  letter-spacing: .35px;
  transition: background .18s ease, color .18s ease !important;
}
:deep(.el-sub-menu__title:hover) { background: var(--bg-hover) !important; color: var(--text-primary) !important; }
:deep(.el-sub-menu.is-opened > .el-sub-menu__title) { color: var(--text-primary) !important; font-weight: 600; }
:deep(.el-sub-menu__title .el-icon) { font-size: 15px; opacity: .82; transition: transform .2s ease, opacity .2s ease; }
:deep(.el-sub-menu__title:hover .el-icon) { transform: translateY(-1px); opacity: 1; }

/* Sub-items */
:deep(.el-sub-menu .el-menu) { background: transparent !important; padding: 1px 0; }
:deep(.el-sub-menu .el-menu-item) {
  height: 33px; line-height: 33px;
  color: var(--text-secondary) !important;
  margin: 1px 10px 1px 20px;
  border-radius: 10px; font-size: 13px; padding-left: 12px !important;
  position: relative;
  transition: background .18s ease, color .18s ease, transform .18s ease !important;
}
:deep(.el-sub-menu .el-menu-item:hover) {
  background: var(--bg-hover) !important;
  color: var(--text-primary) !important;
  transform: translateX(2px);
}
:deep(.el-sub-menu .el-menu-item.is-active) {
  background: var(--bg-hover) !important;
  color: var(--text-primary) !important;
  font-weight: 600;
  box-shadow: inset 0 0 0 1px var(--border-color);
}
:deep(.el-sub-menu .el-menu-item.is-active::before) {
  content: '';
  position: absolute;
  left: 0; top: 24%; height: 52%;
  width: 3px; border-radius: 3px;
  background: var(--accent);
}
:deep(.el-sub-menu .el-menu-item.is-active .el-icon) { color: var(--accent); }

/* Top-level items (no sub) */
.el-menu-item {
  height: 38px; line-height: 38px; color: var(--text-secondary);
  margin: 2px 10px; border-radius: 10px; padding-left: 14px !important; font-size: 13px;
  position: relative;
  transition: background .18s ease, color .18s ease, transform .18s ease !important;
}
.el-menu-item:hover { background: var(--bg-hover); color: var(--text-primary); transform: translateX(2px); }
.el-menu-item.is-active {
  background: var(--bg-hover);
  color: var(--text-primary);
  font-weight: 600;
  box-shadow: inset 0 0 0 1px var(--border-color);
}
.el-menu-item.is-active .el-icon { color: var(--accent); }
.el-menu-item.is-active::before {
  content: '';
  position: absolute;
  left: 0; top: 24%; height: 52%;
  width: 3px; border-radius: 3px;
  background: var(--accent);
}

/* 底部版本信息 */
.sidebar-footer {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 7px 2px 8px;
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

/* Collapsed mode */
.el-menu--collapse .el-menu-item {
  display: flex; align-items: center; justify-content: center;
  padding: 0 !important; margin: 3px auto; width: 40px; height: 40px; border-radius: 11px;
}
.el-menu--collapse .el-menu-item .el-icon { margin: 0; font-size: 18px; }
.el-menu--collapse .el-menu-item.is-active::before { display: none; }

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
</style>