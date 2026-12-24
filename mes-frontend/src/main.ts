/**
 * Virtual Path MES - Main Entry
 * 虚拟路径MES系统入口文件
 */
import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import VChart from 'vue-echarts'
import router from './router'
import App from './App.vue'
import './styles/global.scss'
import './styles/table-modern.scss'
import './styles/ui-refresh.scss'
import './styles/entity-dialogs.scss'
import './styles/basic-lists.scss'
import './utils/echarts'
import { vPermission } from './directives/permission'
import { useSettingsStore } from './stores/settings'
import i18n, { initI18n } from './i18n'

const app = createApp(App)
const pinia = createPinia()

app.component('VChart', VChart)

for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

app.use(pinia)
app.use(i18n)
app.use(router)
app.use(ElementPlus)
app.directive('permission', vPermission)

// 先应用本地缓存的语言 / 外观 / 日志偏好，避免首屏闪烁
initI18n()
useSettingsStore(pinia).initSettings()

app.mount('#app')

// Register the PWA service worker in production builds (operator tablet mode).
if (import.meta.env.PROD && 'serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('/sw.js').catch(() => undefined)
  })
}