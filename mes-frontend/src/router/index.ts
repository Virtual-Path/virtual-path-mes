import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { usePermissionStore } from '@/stores/permission'
import { ElMessage } from 'element-plus'
import NProgress from 'nprogress'
import 'nprogress/nprogress.css'
import { translate } from '@/i18n'

/**
 * Router guard before each route navigation
 */
NProgress.configure({ showSpinner: false })

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login/LoginView.vue')
  },
  {
    path: '/oidc/callback',
    name: 'OidcCallback',
    component: () => import('@/views/login/OidcCallbackView.vue')
  },
  {
    path: '/operator',
    name: 'Operator',
    component: () => import('@/views/operator/OperatorView.vue'),
    meta: { permission: 'workorder:view' }
  },
  {
    path: '/workorder/:id/traveler',
    name: 'WorkOrderTraveler',
    component: () => import('@/views/workorder/WorkOrderTravelerView.vue'),
    meta: { permission: 'workorder:view' }
  },
  {
    path: '/',
    component: () => import('@/views/layout/MainLayout.vue'),
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/dashboard/DashboardView.vue')
      },
      {
        path: 'workorder',
        name: 'WorkOrder',
        component: () => import('@/views/workorder/WorkOrderView.vue'),
        meta: { permission: 'workorder:view' }
      },
      {
        path: 'planning-board',
        name: 'PlanningBoard',
        component: () => import('@/views/schedule/PlanningBoardView.vue'),
        meta: { permission: 'planning:view' }
      },
      {
        path: 'scenario-workbench',
        name: 'ScenarioWorkbench',
        component: () => import('@/views/scenario-workbench/index.vue'),
        meta: { permission: 'planning:view', title: '方案工作台' }
      },
      {
        path: 'dispatch',
        name: 'Dispatch',
        component: () => import('@/views/dispatch/index.vue'),
        meta: { permission: 'planning:view', title: '下发中心' }
      },
      {
        path: 'exceptions',
        name: 'Exceptions',
        component: () => import('@/views/exceptions/index.vue'),
        meta: { permission: 'device:view', title: '异常分级' }
      },
      {
        path: 'plant-twin',
        name: 'PlantTwin',
        component: () => import('@/views/plant-twin/index.vue'),
        meta: { permission: 'planning:view', title: '整厂孪生' }
      },
      {
        path: 'process',
        name: 'Process',
        component: () => import('@/views/process/ProcessView.vue'),
        meta: { permission: 'process:view' }
      },
      {
        path: 'quality',
        name: 'Quality',
        component: () => import('@/views/quality/QualityView.vue'),
        meta: { permission: 'quality:view' }
      },
      {
        path: 'device',
        name: 'Device',
        component: () => import('@/views/device/DeviceView.vue'),
        meta: { permission: 'device:view' }
      },
      {
        path: 'report',
        name: 'Report',
        component: () => import('@/views/report/ReportView.vue'),
        meta: { permission: 'report:view' }
      },
      {
        path: 'profile',
        name: 'Profile',
        component: () => import('@/views/profile/ProfileView.vue')
      },
      {
        path: 'settings',
        name: 'Settings',
        component: () => import('@/views/settings/SettingsView.vue')
      },
      {
        path: 'role',
        name: 'Role',
        component: () => import('@/views/role/RoleView.vue'),
        meta: { permission: 'role:manage' }
      },
      {
        path: 'user',
        name: 'User',
        component: () => import('@/views/user/UserView.vue'),
        meta: { permission: 'user:manage' }
      },
      {
        path: 'alarm',
        name: 'Alarm',
        component: () => import('@/views/alarm/AlarmView.vue'),
        meta: { permission: 'device:view' }
      },
      {
        path: 'menu',
        name: 'Menu',
        component: () => import('@/views/menu/MenuView.vue'),
        meta: { permission: 'role:manage' }
      },
      {
        path: 'permission',
        name: 'Permission',
        component: () => import('@/views/permission/PermissionView.vue'),
        meta: { permission: 'permission:manage' }
      },
      {
        path: 'api-token',
        name: 'ApiToken',
        component: () => import('@/views/api-token/ApiTokenView.vue'),
        meta: { permission: 'user:manage' }
      },
      {
        path: 'audit-log',
        name: 'AuditLog',
        component: () => import('@/views/audit/AuditLogView.vue'),
        meta: { permission: 'user:manage' }
      },
      {
        path: 'webhook',
        name: 'Webhook',
        component: () => import('@/views/webhook/WebhookView.vue'),
        meta: { permission: 'user:manage' }
      },
      {
        path: 'api-docs',
        name: 'ApiDocs',
        component: () => import('@/views/api-docs/ApiDocsView.vue')
      },
      {
        path: 'maintenance',
        name: 'Maintenance',
        component: () => import('@/views/maintenance/MaintenanceView.vue'),
        meta: { permission: 'workorder:view' }
      },
      {
        path: 'knowledge-base',
        name: 'KnowledgeBase',
        component: () => import('@/views/knowledge-base/KnowledgeBaseView.vue'),
        meta: { permission: 'dashboard' }
      },
      {
        path: 'production-line',
        name: 'ProductionLine',
        component: () => import('@/views/production/ProductionLineView.vue'),
        meta: { permission: 'basic:view' }
      },
      {
        path: 'workstation',
        name: 'Workstation',
        component: () => import('@/views/workstation/WorkstationView.vue'),
        meta: { permission: 'basic:view' }
      },
      {
        path: 'material',
        name: 'Material',
        component: () => import('@/views/bom/MaterialView.vue'),
        meta: { permission: 'basic:view' }
      },
      {
        path: 'inventory',
        name: 'Inventory',
        component: () => import('@/views/inventory/InventoryView.vue'),
        meta: { permission: 'inventory:view' }
      },
      {
        path: 'work-calendar',
        name: 'WorkCalendar',
        component: () => import('@/views/schedule/WorkCalendarView.vue'),
        meta: { permission: 'basic:view' }
      },
      {
        path: 'bom',
        name: 'Bom',
        component: () => import('@/views/bom/BomView.vue'),
        meta: { permission: 'basic:view' }
      },
      {
        path: 'ai-assistant',
        name: 'AiAssistant',
        component: () => import('@/views/ai/AiAssistantView.vue'),
        meta: { permission: 'dashboard' }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/dashboard'
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

/**
 * Route navigation guard - check authentication before each route
 */
router.beforeEach(async (to, _from, next) => {
  NProgress.start()
  const userStore = useUserStore()
  
  if (to.path === '/login') {
    if (userStore.token) {
      next('/dashboard')
    } else {
      next()
    }
    return
  }

  // OIDC callback route handles its own token parsing and redirect.
  if (to.path === '/oidc/callback') {
    next()
    return
  }
  
  if (!userStore.token) {
    next('/login')
    return
  }

  if (!userStore.userInfo) {
    try {
      await userStore.getUserInfo()
    } catch (e) {
      await userStore.logout()
      usePermissionStore().reset()
      next('/login')
      return
    }
  }

  const permissionStore = usePermissionStore()
  if (!permissionStore.loaded) {
    await permissionStore.loadCurrentPermissions()
  }
  const required = to.meta.permission as string | undefined
  if (required && !permissionStore.hasPermission(required)) {
    ElMessage.warning(translate('无权限访问该页面'))
    next('/dashboard')
    return
  }

  next()
})

/**
 * Route navigation complete handler
 */
router.afterEach(() => {
  NProgress.done()
})

export default router