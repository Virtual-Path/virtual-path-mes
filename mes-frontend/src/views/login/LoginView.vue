<template>
  <div class="login-page">
    <!-- ===== Brand hero ===== -->
    <section class="login-hero" aria-hidden="true">
      <div class="hero-bg">
        <span class="hero-grid"></span>
        <span class="hero-glow hero-glow--a"></span>
        <span class="hero-glow hero-glow--b"></span>
      </div>

      <div class="hero-inner">
        <div class="hero-brand">
          <div class="brand-lockup">
            <img
              v-if="logoOk"
              class="brand-lockup-img"
              src="/brand-wordmark-dark.svg"
              alt="Virtual Path MES"
              @error="logoOk = false"
            />
            <div v-else class="brand-fallback">
              <span class="brand-kicker"><i></i>VIRTUAL PATH</span>
              <h1>MES</h1>
            </div>
          </div>
          <p class="brand-slogan">{{ $t('虚拟路径MES系统') }}</p>
        </div>

        <div class="feature-list">
          <div class="feature-item">
            <span class="fi-icon"><el-icon><Monitor /></el-icon></span>
            <div class="fi-text">
              <b>{{ $t('数字孪生监控') }}</b>
              <span>{{ $t('3D 工厂实时孪生 · 设备状态一屏总览') }}</span>
            </div>
          </div>
          <div class="feature-item">
            <span class="fi-icon"><el-icon><MagicStick /></el-icon></span>
            <div class="fi-text">
              <b>{{ $t('AI 智能洞察') }}</b>
              <span>{{ $t('生产风险预测 · 告警根因分析 · 智能问答') }}</span>
            </div>
          </div>
          <div class="feature-item">
            <span class="fi-icon"><el-icon><Connection /></el-icon></span>
            <div class="fi-text">
              <b>{{ $t('全链路追溯') }}</b>
              <span>{{ $t('工单 · 工艺 · 质检 · 报表闭环管理') }}</span>
            </div>
          </div>
          <div class="feature-item">
            <span class="fi-icon"><el-icon><DataAnalysis /></el-icon></span>
            <div class="fi-text">
              <b>{{ $t('实时数据流') }}</b>
              <span>{{ $t('MQTT · Kafka · WebSocket 秒级推送') }}</span>
            </div>
          </div>
        </div>
      </div>

      <div class="hero-footer">
        <p>© 2026 {{ APP_NAME }}</p>
        <span class="hero-version">MES v{{ APP_VERSION }}</span>
      </div>
    </section>

    <!-- ===== Login panel ===== -->
    <main class="login-main">
      <div class="login-topbar">
        <div class="login-lang" role="group" :aria-label="$t('界面语言')">
          <button type="button" :class="{ on: locale === 'zh-CN' }" :aria-pressed="locale === 'zh-CN'" @click="changeLanguage('zh-CN')">中文</button>
          <span class="lang-sep" aria-hidden="true">/</span>
          <button type="button" :class="{ on: locale === 'en-US' }" :aria-pressed="locale === 'en-US'" @click="changeLanguage('en-US')">EN</button>
        </div>
        <button
          type="button"
          class="theme-toggle"
          :aria-label="themeStore.isDark ? $t('切换亮色模式') : $t('切换暗色模式')"
          :title="themeStore.isDark ? $t('切换亮色模式') : $t('切换暗色模式')"
          @click="themeStore.toggleTheme()"
        >
          <el-icon><Sunny v-if="themeStore.isDark" /><Moon v-else /></el-icon>
        </button>
      </div>

      <div class="login-shell">
        <div class="login-card">
          <header class="login-header">
            <span class="login-eyebrow">{{ $t('企业级制造执行系统') }}</span>
            <h2>{{ $t('欢迎回来') }}</h2>
            <p>{{ $t('登录您的账户以继续访问 Virtual Path MES') }}</p>
          </header>

          <div class="status-row">
            <span class="status-label">{{ $t('系统状态') }}</span>
            <div class="sys-status" :class="sysOnline ? 'ok' : 'down'" role="status" aria-live="polite">
              <i></i>
              <span v-if="sysChecking">{{ $t('正在检测系统状态…') }}</span>
              <span v-else-if="sysOnline">{{ $t('系统服务正常 · 响应 {ms}ms', { ms: sysLatency }) }}</span>
              <span v-else>{{ $t('后端服务未启动或不可达，请先启动 mes-auth') }}</span>
            </div>
          </div>

          <div class="notice-bar">
            <el-icon><Bell /></el-icon>
            <span class="notice-label">{{ $t('系统公告') }}</span>
            <div class="notice-scroll">
              <span :key="noticeIndex" class="notice-text">{{ currentNotice }}</span>
            </div>
          </div>

          <el-form
            ref="loginFormRef"
            :model="form"
            :rules="rules"
            label-position="top"
            class="login-form"
            @keyup.enter="handleLogin"
          >
            <el-form-item :label="$t('工号 / 用户名')" prop="username">
              <el-input
                id="login-username"
                v-model="form.username"
                :placeholder="$t('请输入用户名')"
                size="large"
                autocomplete="username"
                clearable
              >
                <template #prefix><el-icon><User /></el-icon></template>
              </el-input>
            </el-form-item>

            <el-form-item :label="$t('密码')" prop="password">
              <el-input
                id="login-password"
                v-model="form.password"
                type="password"
                :placeholder="$t('请输入密码')"
                size="large"
                show-password
                autocomplete="current-password"
              >
                <template #prefix><el-icon><Lock /></el-icon></template>
              </el-input>
            </el-form-item>

            <el-form-item :label="$t('验证码')" prop="captcha">
              <div class="captcha-row">
                <el-input
                  id="login-captcha"
                  v-model="form.captcha"
                  :placeholder="$t('请输入验证码')"
                  size="large"
                  class="captcha-input"
                  autocomplete="off"
                >
                  <template #prefix><el-icon><Key /></el-icon></template>
                </el-input>
                <button
                  type="button"
                  class="captcha-refresh"
                  :aria-label="$t('点击刷新验证码')"
                  :title="$t('点击刷新验证码')"
                  @click="drawCaptcha"
                >
                  <canvas ref="captchaRef" class="captcha-canvas" width="112" height="40"></canvas>
                  <span class="captcha-refresh-icon"><el-icon :size="12"><Refresh /></el-icon></span>
                </button>
              </div>
            </el-form-item>

            <div class="form-options">
              <el-checkbox v-model="rememberMe">{{ $t('记住我') }}</el-checkbox>
              <span class="admin-tip">{{ $t('账号由管理员统一开通') }}</span>
            </div>

            <el-button
              type="primary"
              size="large"
              :loading="loading"
              class="login-btn"
              @click="handleLogin"
            >
              <span>{{ loading ? $t('登录中...') : $t('登 录') }}</span>
              <el-icon v-if="!loading" class="login-btn-arrow"><ArrowRight /></el-icon>
            </el-button>
          </el-form>

          <template v-if="oidcConfig.enabled">
            <div class="oidc-divider"><span>{{ $t('或') }}</span></div>
            <el-button size="large" class="oidc-login-btn" :loading="oidcLoading" @click="handleOidcLogin">
              <el-icon><Connection /></el-icon>
              {{ $t('使用 {provider} 单点登录', { provider: oidcConfig.providerName }) }}
            </el-button>
          </template>
        </div>

        <p class="mobile-footer">© 2026 {{ APP_NAME }} · MES v{{ APP_VERSION }}</p>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onUnmounted, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage, FormInstance } from 'element-plus'
import {
  Monitor, MagicStick, Connection, DataAnalysis, User, Lock, Key, Bell,
  ArrowRight, Moon, Sunny, Refresh,
} from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { useThemeStore } from '@/stores/theme'
import { useSettingsStore } from '@/stores/settings'
import { APP_NAME, APP_VERSION } from '@/utils/appMeta'
import { getOidcConfig } from '@/api/auth'

const router = useRouter()
const { t, locale } = useI18n()
const userStore = useUserStore()
const themeStore = useThemeStore()
const settingsStore = useSettingsStore()

const changeLanguage = (lang: string) => {
  settingsStore.setLanguage(lang)
}

const loginFormRef = ref<FormInstance>()
const loading = ref(false)
const rememberMe = ref(false)
const logoOk = ref(true)
const captchaRef = ref<HTMLCanvasElement>()
const captchaText = ref('')

const form = reactive({ username: '', password: '', captcha: '' })
const oidcConfig = ref<{ enabled: boolean; providerName: string; loginUrl?: string }>({ enabled: false, providerName: 'OIDC' })
const oidcLoading = ref(false)

const loadOidcConfig = async () => {
  try {
    const res: any = await getOidcConfig()
    const data = res?.data || res
    if (data && typeof data === 'object') {
      oidcConfig.value = {
        enabled: Boolean(data.enabled),
        providerName: data.providerName || 'OIDC',
        loginUrl: data.loginUrl || '/api/auth/oidc/authorize',
      }
    }
  } catch {
    oidcConfig.value = { enabled: false, providerName: 'OIDC' }
  }
}

const handleOidcLogin = () => {
  oidcLoading.value = true
  window.location.href = oidcConfig.value.loginUrl || '/api/auth/oidc/authorize'
}

/* ===== Announcements (rotating) ===== */
const notices = computed(() => [
  t('【通知】本周五 18:00 进行系统例行维护，请提前保存工作数据'),
  t('【安全】禁止将账号借予他人使用，账号操作全程留痕审计'),
  t('【生产】8 月排产计划已下发，请各班组在排产看板确认'),
  t('【质量】上月一次合格率 98.6%，较上月提升 0.4 个百分点'),
])
const noticeIndex = ref(0)
const currentNotice = computed(() => notices.value[noticeIndex.value % notices.value.length] || '')
let noticeTimer: number | null = null

/* ===== Canvas captcha ===== */
const drawCaptcha = () => {
  const canvas = captchaRef.value
  if (!canvas) return
  const ctx = canvas.getContext('2d')
  if (!ctx) return

  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'
  let text = ''
  for (let i = 0; i < 4; i++) {
    text += chars[Math.floor(Math.random() * chars.length)]
  }
  captchaText.value = text

  const w = canvas.width
  const h = canvas.height
  ctx.clearRect(0, 0, w, h)

  const dark = themeStore.isDark
  ctx.fillStyle = dark ? 'rgba(255,255,255,0.03)' : 'rgba(0,0,0,0.02)'
  ctx.fillRect(0, 0, w, h)

  for (let i = 0; i < 4; i++) {
    ctx.strokeStyle = `rgba(${dark ? '10,132,255' : '59,130,246'}, ${0.25 + Math.random() * 0.3})`
    ctx.beginPath()
    ctx.moveTo(Math.random() * w, Math.random() * h)
    ctx.lineTo(Math.random() * w, Math.random() * h)
    ctx.stroke()
  }

  for (let i = 0; i < text.length; i++) {
    ctx.save()
    ctx.font = `bold ${22 + Math.random() * 4}px Consolas, monospace`
    ctx.fillStyle = dark ? '#c7d2fe' : '#1d4ed8'
    ctx.translate(18 + i * 24, h / 2 + 2)
    ctx.rotate((Math.random() - 0.5) * 0.5)
    ctx.fillText(text[i], -6, 7)
    ctx.restore()
  }

  for (let i = 0; i < 24; i++) {
    ctx.fillStyle = `rgba(${dark ? '255,255,255' : '0,0,0'}, ${0.05 + Math.random() * 0.08})`
    ctx.fillRect(Math.random() * w, Math.random() * h, 1.6, 1.6)
  }
}

watch(() => themeStore.isDark, () => {
  nextTick(() => drawCaptcha())
})

/* ===== System status probe ===== */
const sysOnline = ref(false)
const sysChecking = ref(true)
const sysLatency = ref(0)
let sysTimer: number | null = null

const probeSystem = async () => {
  sysChecking.value = true
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), 4000)
  const t0 = performance.now()
  try {
    const resp = await fetch('/actuator/health', { signal: controller.signal, cache: 'no-store' })
    if (resp.ok) {
      sysOnline.value = true
      sysLatency.value = Math.round(performance.now() - t0)
    } else {
      sysOnline.value = false
    }
  } catch {
    sysOnline.value = false
  } finally {
    clearTimeout(timer)
    sysChecking.value = false
  }
}

/* ===== Validation and submit ===== */
const rules = computed(() => ({
  username: [
    { required: true, message: t('请输入用户名'), trigger: 'blur' },
    { min: 2, max: 20, message: t('长度 2-20 个字符'), trigger: 'blur' },
  ],
  password: [
    { required: true, message: t('请输入密码'), trigger: 'blur' },
    { min: 8, max: 32, message: t('长度 8-32 个字符'), trigger: 'blur' },
  ],
  captcha: [{ required: true, message: t('请输入验证码'), trigger: 'blur' }],
}))

const handleLogin = async () => {
  if (!loginFormRef.value || loading.value) return
  await loginFormRef.value.validate(async (valid) => {
    if (!valid) return

    if (form.captcha.trim().toUpperCase() !== captchaText.value.toUpperCase()) {
      ElMessage.error(t('验证码错误'))
      form.captcha = ''
      drawCaptcha()
      return
    }

    loading.value = true
    try {
      await userStore.login(form.username, form.password, rememberMe.value)
      ElMessage.success(t('登录成功'))
      localStorage.setItem('mes-last-username', form.username)
      router.push('/')
    } catch (error: any) {
      ElMessage.error(error?.response?.data?.message || error?.message || t('登录失败'))
      drawCaptcha()
    } finally {
      loading.value = false
    }
  })
}

onMounted(() => {
  drawCaptcha()
  probeSystem()
  loadOidcConfig()
  sysTimer = window.setInterval(probeSystem, 15000)
  noticeTimer = window.setInterval(() => {
    noticeIndex.value = (noticeIndex.value + 1) % notices.value.length
  }, 6000)
  const last = localStorage.getItem('mes-last-username')
  if (last) form.username = last
})

onUnmounted(() => {
  if (sysTimer) clearInterval(sysTimer)
  if (noticeTimer) clearInterval(noticeTimer)
})
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  background: var(--bg-app);
  color: var(--text-primary);
}

/* ===== Left brand hero ===== */
.login-hero {
  position: relative;
  flex: 0 0 48%;
  width: 48%;
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 44px 52px 30px;
  background: #0A0B0D;
  overflow: hidden;
  isolation: isolate;
}
.hero-bg { position: absolute; inset: 0; pointer-events: none; z-index: -1; }
.hero-grid {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(242, 240, 233, 0.045) 1px, transparent 1px),
    linear-gradient(90deg, rgba(242, 240, 233, 0.045) 1px, transparent 1px);
  background-size: 64px 64px;
  mask-image: radial-gradient(ellipse at 50% 42%, black 15%, transparent 78%);
  -webkit-mask-image: radial-gradient(ellipse at 50% 42%, black 15%, transparent 78%);
}
.hero-glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(8px);
  opacity: 0.85;
}
.hero-glow--a {
  width: 420px;
  height: 420px;
  top: -140px;
  left: -120px;
  background: radial-gradient(circle, rgba(10, 132, 255, 0.22), transparent 68%);
}
.hero-glow--b {
  width: 360px;
  height: 360px;
  right: -120px;
  bottom: -140px;
  background: radial-gradient(circle, rgba(56, 189, 248, 0.14), transparent 70%);
}

.hero-inner {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 34px;
  max-width: 460px;
  width: 100%;
  margin: 0 auto;
}
.hero-brand { display: flex; flex-direction: column; align-items: center; }
.brand-lockup {
  width: 100%;
  max-width: 430px;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 18px;
}
.brand-lockup-img { display: block; width: 100%; height: auto; }
.brand-fallback { display: flex; flex-direction: column; align-items: center; gap: 8px; }
.brand-kicker {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 3px;
  line-height: 1;
  color: rgba(242, 240, 233, 0.55);
}
.brand-kicker i { width: 8px; height: 8px; background: #0A84FF; flex-shrink: 0; }
.brand-fallback h1 {
  margin: 0;
  font-size: 56px;
  font-weight: 900;
  line-height: 0.9;
  letter-spacing: 4px;
  color: #F2F0E9;
}
.brand-slogan {
  text-align: center;
  color: rgba(242, 240, 233, 0.52);
  font-size: 14px;
  letter-spacing: 3px;
  margin: 0;
}

.feature-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  width: 100%;
}
.feature-item {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 14px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(242, 240, 233, 0.08);
  transition: border-color 0.18s ease, background 0.18s ease;
}
.feature-item:hover {
  border-color: rgba(10, 132, 255, 0.35);
  background: rgba(10, 132, 255, 0.06);
}
.fi-icon {
  width: 36px;
  height: 36px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  background: rgba(10, 132, 255, 0.14);
  border: 1px solid rgba(10, 132, 255, 0.32);
  color: #4DA6FF;
  flex-shrink: 0;
  font-size: 17px;
}
.fi-text { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.fi-text b { color: rgba(242, 240, 233, 0.94); font-size: 13px; font-weight: 600; line-height: 1.35; }
.fi-text span { color: rgba(242, 240, 233, 0.48); font-size: 11.5px; line-height: 1.55; }

.hero-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  color: rgba(242, 240, 233, 0.34);
  font-size: 12px;
  position: relative;
  z-index: 1;
}
.hero-footer p { margin: 0; }
.hero-version {
  padding: 3px 9px;
  border-radius: 999px;
  border: 1px solid rgba(242, 240, 233, 0.12);
  font-family: Consolas, monospace;
  font-size: 10.5px;
  letter-spacing: 0.5px;
}

/* ===== Right login panel ===== */
.login-main {
  position: relative;
  flex: 1;
  min-width: 0;
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 76px 36px 36px;
  background:
    radial-gradient(600px 360px at 85% 8%, var(--accent-light), transparent 70%),
    var(--bg-app);
}
.login-topbar {
  position: absolute;
  top: 22px;
  right: 28px;
  display: flex;
  align-items: center;
  gap: 8px;
  z-index: 5;
}
.login-lang {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px;
  border-radius: 999px;
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  box-shadow: var(--shadow-sm);
}
.login-lang button {
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  font: inherit;
  font-size: 12px;
  font-weight: 500;
  padding: 4px 10px;
  border-radius: 999px;
  cursor: pointer;
  transition: background 0.16s ease, color 0.16s ease;
}
.login-lang button:hover { color: var(--text-primary); }
.login-lang button.on { background: var(--accent); color: #fff; font-weight: 600; }
.login-lang .lang-sep { color: var(--text-muted); font-size: 11px; }
.theme-toggle {
  width: 34px;
  height: 34px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 999px;
  border: 1px solid var(--border-color);
  background: var(--bg-card);
  color: var(--text-secondary);
  cursor: pointer;
  box-shadow: var(--shadow-sm);
  transition: color 0.16s ease, border-color 0.16s ease, background 0.16s ease;
}
.theme-toggle:hover { color: var(--accent); border-color: var(--accent); background: var(--bg-hover); }
.theme-toggle:focus-visible,
.login-lang button:focus-visible,
.captcha-refresh:focus-visible,
.login-btn:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}

.login-shell { width: min(430px, 100%); }
.login-card {
  padding: 30px 32px 28px;
  border-radius: 20px;
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  box-shadow: var(--shadow-lg);
}
.login-header { margin-bottom: 20px; }
.login-eyebrow {
  display: inline-block;
  margin-bottom: 8px;
  color: var(--accent);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 1.6px;
  text-transform: uppercase;
}
.login-header h2 {
  margin: 0 0 6px;
  font-size: 25px;
  font-weight: 750;
  letter-spacing: -0.2px;
  color: var(--text-primary);
}
.login-header p { margin: 0; font-size: 13px; line-height: 1.55; color: var(--text-muted); }

.status-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}
.status-label { font-size: 11px; color: var(--text-muted); letter-spacing: 0.4px; flex-shrink: 0; }
.sys-status {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 5px 10px;
  border-radius: 999px;
  font-size: 11.5px;
  min-width: 0;
  line-height: 1.35;
}
.sys-status i { width: 7px; height: 7px; border-radius: 50%; flex-shrink: 0; }
.sys-status.ok { background: var(--success-light); color: var(--success); }
.sys-status.ok i { background: var(--success); box-shadow: 0 0 8px var(--success); animation: pulse-green 2s ease-in-out infinite; }
.sys-status.down { background: var(--warning-light); color: var(--warning); }
.sys-status.down i { background: var(--warning); }
.sys-status span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
@keyframes pulse-green {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.4; }
}

.notice-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 11px;
  border-radius: 10px;
  background: var(--accent-light);
  border: 1px solid var(--border-light);
  margin-bottom: 20px;
  overflow: hidden;
}
.notice-bar .el-icon { color: var(--accent); flex-shrink: 0; }
.notice-label {
  font-size: 11px;
  font-weight: 600;
  color: var(--accent);
  flex-shrink: 0;
  padding-right: 7px;
  border-right: 1px solid var(--border-color);
}
.notice-scroll { flex: 1; min-width: 0; overflow: hidden; }
.notice-text {
  display: inline-block;
  font-size: 11.5px;
  color: var(--text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 100%;
  animation: notice-in 0.4s ease;
}
@keyframes notice-in {
  from { opacity: 0; transform: translateY(6px); }
  to { opacity: 1; transform: translateY(0); }
}

.login-form :deep(.el-form-item) { margin-bottom: 16px; }
.login-form :deep(.el-form-item__label) {
  margin-bottom: 6px;
  padding: 0;
  height: auto;
  line-height: 1.4;
  font-size: 12px;
  font-weight: 600;
  color: var(--text-secondary);
}
.login-form :deep(.el-input__wrapper) {
  border-radius: 10px;
  padding: 2px 13px;
  background: var(--bg-input);
  box-shadow: 0 0 0 1px var(--border-color) inset;
  transition: box-shadow 0.16s ease, background 0.16s ease;
}
.login-form :deep(.el-input__wrapper:hover) { box-shadow: 0 0 0 1px var(--border-strong, var(--border-color)) inset; }
.login-form :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1px var(--accent) inset, 0 0 0 3px var(--accent-light);
}
.login-form :deep(.el-input__inner) { height: 42px; color: var(--text-primary); }
.login-form :deep(.el-form-item__error) { padding-top: 3px; font-size: 11.5px; }

.captcha-row { display: flex; gap: 10px; width: 100%; }
.captcha-input { flex: 1; min-width: 0; }
.captcha-refresh {
  position: relative;
  width: 112px;
  height: 42px;
  padding: 0;
  border-radius: 10px;
  border: 1px solid var(--border-color);
  background: var(--bg-input);
  cursor: pointer;
  flex-shrink: 0;
  overflow: hidden;
  transition: border-color 0.16s ease;
}
.captcha-refresh:hover { border-color: var(--accent); }
.captcha-canvas { width: 100%; height: 100%; display: block; }
.captcha-refresh-icon {
  position: absolute;
  right: 4px;
  bottom: 4px;
  width: 18px;
  height: 18px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 5px;
  background: var(--bg-card);
  color: var(--text-tertiary);
  border: 1px solid var(--border-light);
  opacity: 0.85;
}

.form-options {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  margin: 2px 0 18px;
}
.form-options :deep(.el-checkbox__label) { color: var(--text-muted); font-size: 12.5px; }
.admin-tip { font-size: 11.5px; color: var(--text-muted); text-align: right; }

.login-btn {
  width: 100%;
  height: 46px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 2px;
  border-radius: 10px;
  border: none;
  background: linear-gradient(135deg, var(--accent), var(--accent-hover, var(--accent)));
  box-shadow: 0 10px 22px -12px var(--accent);
  transition: filter 0.16s ease, transform 0.16s ease, box-shadow 0.16s ease;
}
.login-btn:hover { filter: brightness(1.05); transform: translateY(-1px); box-shadow: 0 14px 24px -12px var(--accent); }
.login-btn:active { transform: translateY(0); }
.login-btn :deep(> span) { display: inline-flex; align-items: center; justify-content: center; gap: 8px; }
.login-btn-arrow { font-size: 15px; transition: transform 0.16s ease; }
.login-btn:hover .login-btn-arrow { transform: translateX(3px); }

.mobile-footer {
  display: none;
  margin: 16px 0 0;
  text-align: center;
  font-size: 11.5px;
  color: var(--text-muted);
}

@media (max-width: 1024px) {
  .login-page { flex-direction: column; }
  .login-hero { flex: none; width: 100%; min-height: 0; padding: 26px 24px 22px; }
  .hero-inner { max-width: 640px; gap: 16px; }
  .hero-brand { gap: 0; }
  .brand-lockup { max-width: 300px; margin-bottom: 6px; }
  .brand-fallback h1 { font-size: 38px; letter-spacing: 3px; }
  .brand-kicker { font-size: 9px; letter-spacing: 2.2px; }
  .brand-slogan { font-size: 12px; letter-spacing: 2px; }
  .feature-list { display: none; }
  .hero-footer { display: none; }
  .login-main { min-height: 0; flex: 1; padding: 64px 20px 32px; }
  .login-topbar { top: 16px; right: 18px; }
  .login-card { padding: 26px 24px 24px; border-radius: 16px; }
  .mobile-footer { display: block; }
}

@media (max-width: 480px) {
  .login-main { padding: 58px 14px 24px; align-items: flex-start; }
  .login-card { padding: 22px 18px 20px; }
  .login-header h2 { font-size: 22px; }
  .status-row { align-items: flex-start; flex-direction: column; gap: 6px; }
  .sys-status { width: 100%; border-radius: 9px; }
  .sys-status span { white-space: normal; }
  .notice-label { display: none; }
  .form-options { flex-wrap: wrap; }
  .admin-tip { text-align: left; }
}

@media (prefers-reduced-motion: reduce) {
  .sys-status.ok i,
  .notice-text,
  .login-btn,
  .login-btn-arrow { animation: none; transition: none; }
}
.oidc-divider { display: flex; align-items: center; gap: 10px; margin: 16px 0; color: var(--text-muted); font-size: 12px; }
.oidc-divider::before, .oidc-divider::after { content: ''; flex: 1; height: 1px; background: var(--border-light); }
.oidc-login-btn { width: 100%; }
</style>
