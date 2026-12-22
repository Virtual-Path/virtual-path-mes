<template>
  <div class="settings-container">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Setting /></el-icon>
          <h1>{{ $t('系统设置') }}</h1>
        </div>
        <p class="page-desc">{{ $t('管理外观、生产、设备、质量、通知与数据偏好，保存后同步到当前账号并即时生效') }}</p>
      </div>
      <div class="header-actions">
        <span v-if="dirty" class="dirty-badge"><i></i>{{ $t('有未保存的更改') }}</span>
        <el-button :disabled="saving" @click="handleResetDefaults">
          <el-icon><RefreshLeft /></el-icon>
          {{ $t('恢复默认') }}
        </el-button>
        <el-button type="primary" class="save-btn" :loading="saving" @click="handleSave">
          <el-icon v-if="!saving"><Check /></el-icon>
          {{ $t('保存设置') }}
        </el-button>
      </div>
    </div>

    <div v-loading="loading" class="settings-layout">
      <!-- 左侧分组导航 -->
      <aside class="settings-nav">
        <button
          v-for="s in sections"
          :key="s.key"
          type="button"
          class="nav-item"
          :class="{ active: activeSection === s.key }"
          @click="activeSection = s.key"
        >
          <span class="nav-icon"><el-icon><component :is="s.icon" /></el-icon></span>
          <span class="nav-text">
            <b>{{ $t(s.label) }}</b>
            <small>{{ $t(s.hint) }}</small>
          </span>
        </button>
        <div class="nav-foot">
          <span class="nav-foot-label">{{ $t('当前生效') }}</span>
          <div class="nav-foot-tags">
            <span>{{ themeStore.isDark ? $t('暗色主题') : $t('亮色主题') }}</span>
            <span v-if="settings.compactMode">{{ $t('紧凑模式') }}</span>
            <span v-if="!settings.animation">{{ $t('动画已关闭') }}</span>
            <span>{{ refreshSummary }}</span>
          </div>
        </div>
      </aside>

      <!-- 右侧设置面板 -->
      <section class="settings-main">
        <!-- 外观 -->
        <template v-if="activeSection === 'appearance'">
          <div class="settings-section">
            <div class="section-head">
              <div>
                <h2>{{ $t('语言') }}</h2>
                <p>{{ $t('选择界面显示语言，切换后立即生效，AI 回复语言将同步适配') }}</p>
              </div>
            </div>
            <div class="language-picker">
              <button
                v-for="l in SUPPORTED_LOCALES"
                :key="l.value"
                type="button"
                class="language-option"
                :class="{ active: settings.language === l.value }"
                @click="changeLanguage(l.value)"
              >
                <span class="lang-native">{{ l.value === 'zh-CN' ? '中文' : 'English' }}</span>
                <small>{{ l.englishLabel }}</small>
                <span v-if="settings.language === l.value" class="theme-check"><el-icon><Check /></el-icon></span>
              </button>
            </div>
          </div>

          <div class="settings-section">
            <div class="section-head">
              <div>
                <h2>{{ $t('主题模式') }}</h2>
                <p>{{ $t('切换系统明暗主题，立即生效并保存在当前浏览器') }}</p>
              </div>
            </div>
            <div class="theme-picker">
              <button type="button" class="theme-option" :class="{ active: themeStore.isDark }" @click="themeStore.setTheme(true)">
                <div class="theme-preview dark-preview">
                  <span class="tp-side"></span>
                  <div class="tp-main">
                    <span class="tp-bar"></span>
                    <span class="tp-bar short"></span>
                    <div class="tp-cards"><i></i><i></i><i></i></div>
                  </div>
                </div>
                <div class="theme-option-meta">
                  <span><el-icon><Moon /></el-icon>{{ $t('暗色模式') }}</span>
                  <em>{{ $t('中性石墨底色，适合长时间监控与大屏展示') }}</em>
                </div>
                <span v-if="themeStore.isDark" class="theme-check"><el-icon><Check /></el-icon></span>
              </button>
              <button type="button" class="theme-option" :class="{ active: !themeStore.isDark }" @click="themeStore.setTheme(false)">
                <div class="theme-preview light-preview">
                  <span class="tp-side"></span>
                  <div class="tp-main">
                    <span class="tp-bar"></span>
                    <span class="tp-bar short"></span>
                    <div class="tp-cards"><i></i><i></i><i></i></div>
                  </div>
                </div>
                <div class="theme-option-meta">
                  <span><el-icon><Sunny /></el-icon>{{ $t('亮色模式') }}</span>
                  <em>{{ $t('清爽白灰配色，适合日常办公与打印场景') }}</em>
                </div>
                <span v-if="!themeStore.isDark" class="theme-check"><el-icon><Check /></el-icon></span>
              </button>
            </div>
          </div>

          <div class="settings-section">
            <div class="section-head">
              <div>
                <h2>{{ $t('界面偏好') }}</h2>
                <p>{{ $t('调整界面密度与动效，保存后立即生效') }}</p>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('紧凑模式') }}</span>
                <span class="setting-desc">{{ $t('缩小页面留白、表格行高与卡片间距，同屏展示更多数据') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.compactMode" />
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('动画效果') }}</span>
                <span class="setting-desc">{{ $t('启用页面切换、卡片悬浮与控件过渡动画；关闭后界面响应更直接') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.animation" />
              </div>
            </div>
          </div>
        </template>

        <!-- 生产管理 -->
        <template v-else-if="activeSection === 'production'">
          <div class="settings-section">
            <div class="section-head">
              <div>
                <h2>{{ $t('工单与报工') }}</h2>
                <p>{{ $t('控制工单创建、报工审核与自动结单规则') }}</p>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('工单自动编号') }}</span>
                <span class="setting-desc">{{ $t('开启后新建工单由系统生成编号（WO + 时间 + 序列）；关闭后创建工单时需手动填写编号') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.autoOrderNo" />
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('默认工艺模板') }}</span>
                <span class="setting-desc">{{ $t('新建工单时默认选中的工艺模板，可在工单对话框中调整') }}</span>
              </div>
              <div class="setting-control">
                <el-select
                  v-model="settings.defaultTemplate"
                  clearable
                  filterable
                  :placeholder="$t('不指定')"
                  :loading="templatesLoading"
                  style="width: 240px"
                >
                  <el-option
                    v-if="templateMissing"
                    :label="$t('模板 #{id}（不存在）', { id: settings.defaultTemplate })"
                    :value="settings.defaultTemplate"
                  />
                  <el-option
                    v-for="tpl in templates"
                    :key="tpl.id"
                    :label="`${tpl.templateName}${tpl.templateCode ? ' · ' + tpl.templateCode : ''}`"
                    :value="Number(tpl.id)"
                  />
                </el-select>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('报工审核') }}</span>
                <span class="setting-desc">{{ $t('开启后报工先进入待审核队列，主管审核通过后才计入工单完成数量') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.reportApproval" />
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('报工自动结单') }}</span>
                <span class="setting-desc">{{ $t('当工单累计完成数量达到计划数量后，自动完成工单') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.autoCompleteOrder" />
              </div>
            </div>
          </div>
        </template>

        <!-- 设备管理 -->
        <template v-else-if="activeSection === 'device'">
          <div class="settings-section">
            <div class="section-head">
              <div>
                <h2>{{ $t('设备监控') }}</h2>
                <p>{{ $t('控制设备在线判定、温度告警阈值与实时推送') }}</p>
              </div>
            </div>
            <div class="section-note">
              <el-icon><InfoFilled /></el-icon>
              <span>{{ $t('以下阈值作用于客户端设备监控、卡片高亮与告警通知；后端设备模拟器产生的告警事件仍会正常入库。') }}</span>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('设备心跳超时') }}</span>
                <span class="setting-desc">{{ $t('设备超过该时间未上报心跳即判定为心跳超时，并触发设备告警通知') }}</span>
              </div>
              <div class="setting-control">
                <el-input-number v-model="settings.heartbeatTimeout" :min="10" :max="300" :step="5" controls-position="right" style="width: 124px" />
                <span class="control-unit">{{ $t('秒') }}</span>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('温度告警阈值') }}</span>
                <span class="setting-desc">{{ $t('设备温度超过该值时卡片高亮告警，并推送温度超限通知') }}</span>
              </div>
              <div class="setting-control">
                <el-input-number v-model="settings.tempThreshold" :min="40" :max="100" :step="1" controls-position="right" style="width: 124px" />
                <span class="control-unit">°C</span>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('WebSocket 实时推送') }}</span>
                <span class="setting-desc">{{ $t('通过 WebSocket 实时接收设备状态变化；关闭后仅按自动刷新间隔轮询') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.wsPush" />
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('设备控制权限') }}</span>
                <span class="setting-desc">{{ $t('允许在设备监控页远程启动 / 停止设备；关闭后隐藏启停按钮') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.deviceControl" />
              </div>
            </div>
          </div>
        </template>

        <!-- 质量管理 -->
        <template v-else-if="activeSection === 'quality'">
          <div class="settings-section">
            <div class="section-head">
              <div>
                <h2>{{ $t('质量检验') }}</h2>
                <p>{{ $t('控制质检默认值、缺陷自动标记与产品追溯') }}</p>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('默认质检类型') }}</span>
                <span class="setting-desc">{{ $t('新建质检记录时默认选中的检验类型') }}</span>
              </div>
              <div class="setting-control">
                <el-select v-model="settings.defaultQcType" style="width: 190px">
                  <el-option :label="$t('IPQC · 制程检验')" value="IPQC" />
                  <el-option :label="$t('FQC · 最终检验')" value="FQC" />
                  <el-option :label="$t('OQC · 出货检验')" value="OQC" />
                </el-select>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('不良品自动标记') }}</span>
                <span class="setting-desc">{{ $t('报工存在不良数量时，自动生成一条不合格质检记录并标记缺陷') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.autoMarkDefect" />
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('质量追溯') }}</span>
                <span class="setting-desc">{{ $t('启用产品全生命周期追溯，展示质检卡片上的「追溯」入口与生产工序链路') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.traceability" />
              </div>
            </div>
          </div>
        </template>

        <!-- 通知设置 -->
        <template v-else-if="activeSection === 'notify'">
          <div class="settings-section">
            <div class="section-head">
              <div>
                <h2>{{ $t('消息通知') }}</h2>
                <p>{{ $t('控制哪些事件进入右上角通知中心并弹出提醒') }}</p>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('设备告警通知') }}</span>
                <span class="setting-desc">{{ $t('设备离线、心跳超时或温度超过阈值时推送通知') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.deviceAlarmNotify" />
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('工单进度通知') }}</span>
                <span class="setting-desc">{{ $t('工单创建、下发、开工、报工、审核与完成时记录到通知中心') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.orderNotify" />
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('质量异常通知') }}</span>
                <span class="setting-desc">{{ $t('质检不合格或自动标记不良品时弹出质量异常通知') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.qualityNotify" />
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('系统公告') }}</span>
                <span class="setting-desc">{{ $t('接收系统版本就绪公告与系统级消息') }}</span>
              </div>
              <div class="setting-control">
                <el-switch v-model="settings.systemNotify" />
              </div>
            </div>
            <div class="setting-row test-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('通知测试') }}</span>
                <span class="setting-desc">{{ $t('按对应开关发送一条测试通知，验证通知中心与弹窗效果') }}</span>
              </div>
              <div class="setting-control test-btns">
                <el-button size="small" @click="sendTest('device')">{{ $t('设备告警') }}</el-button>
                <el-button size="small" @click="sendTest('order')">{{ $t('工单进度') }}</el-button>
                <el-button size="small" @click="sendTest('quality')">{{ $t('质量异常') }}</el-button>
                <el-button size="small" @click="sendTest('system')">{{ $t('系统公告') }}</el-button>
              </div>
            </div>
          </div>
        </template>

        <!-- 数据设置 -->
        <template v-else-if="activeSection === 'data'">
          <div class="settings-section">
            <div class="section-head">
              <div>
                <h2>{{ $t('数据与日志') }}</h2>
                <p>{{ $t('控制页面自动刷新频率、本地历史保留与浏览器控制台日志级别') }}</p>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('数据自动刷新') }}</span>
                <span class="setting-desc">{{ $t('工单、质量、设备、报警、工作台等页面按该间隔自动刷新数据；选择「关闭」后仅手动刷新') }}</span>
              </div>
              <div class="setting-control">
                <el-select v-model="settings.autoRefresh" style="width: 140px">
                  <el-option :label="$t('5 秒')" :value="5" />
                  <el-option :label="$t('10 秒')" :value="10" />
                  <el-option :label="$t('30 秒')" :value="30" />
                  <el-option :label="$t('1 分钟')" :value="60" />
                  <el-option :label="$t('关闭自动刷新')" :value="0" />
                </el-select>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('历史数据保留') }}</span>
                <span class="setting-desc">{{ $t('通知中心本地历史记录的保留天数，超期记录将在启动或推送时自动清理') }}</span>
              </div>
              <div class="setting-control">
                <el-select v-model="settings.dataRetention" style="width: 140px">
                  <el-option :label="$t('30 天')" :value="30" />
                  <el-option :label="$t('90 天')" :value="90" />
                  <el-option :label="$t('180 天')" :value="180" />
                  <el-option :label="$t('365 天')" :value="365" />
                  <el-option :label="$t('730 天')" :value="730" />
                </el-select>
              </div>
            </div>
            <div class="setting-row">
              <div class="setting-info">
                <span class="setting-label">{{ $t('日志级别') }}</span>
                <span class="setting-desc">{{ $t('浏览器控制台日志输出级别，低于该级别的日志将被过滤（ERROR 仅保留错误）') }}</span>
              </div>
              <div class="setting-control">
                <el-select v-model="settings.logLevel" style="width: 140px">
                  <el-option :label="$t('DEBUG · 调试')" value="DEBUG" />
                  <el-option :label="$t('INFO · 常规')" value="INFO" />
                  <el-option :label="$t('WARN · 警告')" value="WARN" />
                  <el-option :label="$t('ERROR · 仅错误')" value="ERROR" />
                </el-select>
              </div>
            </div>
          </div>
        </template>

        <!-- 关于 -->
        <template v-else>
          <div class="settings-section">
            <div class="about-hero">
              <div class="about-brand">
                <span class="about-mark"><el-icon><Cpu /></el-icon></span>
                <div>
                  <b>{{ APP_NAME }}</b>
                  <small>{{ $t('虚拟路径制造执行系统 · 开源 MES 平台') }}</small>
                </div>
              </div>
              <div class="about-badges">
                <span class="about-ver">v{{ APP_VERSION }}</span>
                <a class="about-license" :href="LICENSE_URL" target="_blank" rel="noopener noreferrer">{{ $t('MIT 开源') }}</a>
              </div>
            </div>

            <!-- 开源信息 -->
            <div class="open-source-card">
              <div class="open-source-head">
                <span class="open-source-title">
                  <el-icon><Connection /></el-icon>
                  {{ $t('开源信息') }}
                </span>
                <span class="open-source-tag">Open Source · {{ LICENSE_NAME }}</span>
              </div>
              <div class="open-source-grid">
                <a class="os-item" :href="AUTHOR_URL" target="_blank" rel="noopener noreferrer">
                  <span class="os-label">{{ $t('开源作者') }}</span>
                  <span class="os-value">{{ AUTHOR_NAME }}<em>{{ AUTHOR_DISPLAY_NAME }}</em></span>
                  <span class="os-link">github.com/{{ AUTHOR_NAME }} <el-icon><Link /></el-icon></span>
                </a>
                <a class="os-item" :href="REPO_URL" target="_blank" rel="noopener noreferrer">
                  <span class="os-label">{{ $t('开源仓库') }}</span>
                  <span class="os-value">{{ GITHUB_OWNER }} / {{ GITHUB_REPO }}</span>
                  <span class="os-link">github.com/{{ GITHUB_OWNER }}/{{ GITHUB_REPO }} <el-icon><Link /></el-icon></span>
                </a>
                <a class="os-item" :href="LICENSE_URL" target="_blank" rel="noopener noreferrer">
                  <span class="os-label">{{ $t('开源协议') }}</span>
                  <span class="os-value">{{ LICENSE_NAME }}</span>
                  <span class="os-link">{{ $t('允许学习、商用与二次开发') }} <el-icon><Link /></el-icon></span>
                </a>
                <div class="os-item os-item--static">
                  <span class="os-label">{{ $t('贡献者') }}</span>
                  <div class="contributor-list" role="list" :aria-label="$t(CONTRIBUTORS_TEXT)">
                    <a
                      v-for="contributor in CONTRIBUTORS"
                      :key="contributor.login"
                      class="contributor-chip"
                      :href="contributor.url"
                      target="_blank"
                      rel="noopener noreferrer"
                      :title="contributor.login"
                      role="listitem"
                    >
                      <img :src="contributor.avatar" :alt="contributor.login" width="26" height="26" loading="lazy" />
                      <span>{{ contributor.login }}</span>
                    </a>
                  </div>
                  <span class="os-link">{{ $t('欢迎提交 Issue 与 Pull Request 参与共建') }}</span>
                </div>
              </div>
              <div class="os-links">
                <a :href="REPO_URL" target="_blank" rel="noopener noreferrer"><el-icon><Link /></el-icon>{{ $t('GitHub 仓库') }}</a>
                <a :href="AUTHOR_URL" target="_blank" rel="noopener noreferrer"><el-icon><User /></el-icon>{{ $t('作者主页') }}</a>
                <a :href="RELEASES_URL" target="_blank" rel="noopener noreferrer"><el-icon><Promotion /></el-icon>{{ $t('发布版本') }}</a>
                <a :href="ISSUES_URL" target="_blank" rel="noopener noreferrer"><el-icon><ChatDotRound /></el-icon>{{ $t('问题反馈') }}</a>
                <a :href="CONTRIBUTING_URL" target="_blank" rel="noopener noreferrer"><el-icon><Share /></el-icon>{{ $t('参与贡献') }}</a>
                <a :href="CHANGELOG_URL" target="_blank" rel="noopener noreferrer"><el-icon><Document /></el-icon>{{ $t('更新日志') }}</a>
              </div>
            </div>

            <div class="about-grid">
              <div class="about-item">
                <span class="about-label">{{ $t('系统名称') }}</span>
                <span class="about-value">{{ APP_NAME }}</span>
              </div>
              <div class="about-item">
                <span class="about-label">{{ $t('系统版本') }}</span>
                <span class="about-value">v{{ APP_VERSION }}</span>
              </div>
              <div class="about-item">
                <span class="about-label">{{ $t('前端技术') }}</span>
                <span class="about-value">Vue 3 + TypeScript + Element Plus + ECharts</span>
              </div>
              <div class="about-item">
                <span class="about-label">{{ $t('后端技术') }}</span>
                <span class="about-value">Spring Cloud + MyBatis-Plus + MySQL + Redis</span>
              </div>
              <div class="about-item">
                <span class="about-label">{{ $t('AI 服务') }}</span>
                <span class="about-value">Python + FastAPI + LightGBM + XGBoost</span>
              </div>
              <div class="about-item">
                <span class="about-label">{{ $t('设备接入') }}</span>
                <span class="about-value">.NET 8 + MQTT + Kafka + WebSocket</span>
              </div>
            </div>
            <div class="about-actions">
              <el-button type="primary" plain @click="openUpdate">
                <el-icon><Refresh /></el-icon>
                {{ $t('检查更新') }}
              </el-button>
              <el-button plain @click="docsVisible = true">
                <el-icon><Link /></el-icon>
                {{ $t('系统文档') }}
              </el-button>
              <el-button plain @click="supportVisible = true">
                <el-icon><Service /></el-icon>
                {{ $t('技术支持') }}
              </el-button>
            </div>
          </div>
        </template>
      </section>
    </div>

    <!-- 检查更新 -->
    <el-dialog v-model="updateVisible" :title="$t('检查更新')" width="460px">
      <div class="update-box">
        <div class="update-row">
          <span>{{ $t('当前版本') }}</span>
          <b>v{{ APP_VERSION }}</b>
        </div>
        <div class="update-row">
          <span>{{ $t('最新版本') }}</span>
          <b v-if="updateState === 'checking'">{{ $t('检测中...') }}</b>
          <b v-else-if="updateLatest">{{ updateLatest }}</b>
          <b v-else>—</b>
        </div>
        <div class="update-result" :class="updateState">
          <el-icon v-if="updateState === 'checking'" class="is-loading"><Refresh /></el-icon>
          <el-icon v-else-if="updateState === 'error'"><Warning /></el-icon>
          <el-icon v-else-if="updateState === 'done'"><CircleCheck /></el-icon>
          <span>{{ updateMessage }}</span>
        </div>
        <a v-if="updateUrl && updateState === 'done'" class="update-link" :href="updateUrl" target="_blank" rel="noopener noreferrer">
          {{ $t('查看发布说明') }} <el-icon><Link /></el-icon>
        </a>
      </div>
      <template #footer>
        <el-button @click="updateVisible = false">{{ $t('关闭') }}</el-button>
        <el-button type="primary" :loading="updateState === 'checking'" @click="checkUpdate">{{ $t('重新检查') }}</el-button>
      </template>
    </el-dialog>

    <!-- 系统文档 -->
    <el-dialog v-model="docsVisible" :title="$t('系统文档')" width="560px">
      <p class="dialog-tip">{{ $t('以下文档托管在代码仓库中，将在新窗口打开。') }}</p>
      <div class="doc-list">
        <a v-for="d in DOC_LINKS" :key="d.url" class="doc-link" :href="d.url" target="_blank" rel="noopener noreferrer">
          <div>
            <b>{{ $t(d.title) }}</b>
            <small>{{ $t(d.desc) }}</small>
          </div>
          <el-icon><Link /></el-icon>
        </a>
      </div>
      <template #footer>
        <el-button type="primary" @click="docsVisible = false">{{ $t('关闭') }}</el-button>
      </template>
    </el-dialog>

    <!-- 技术支持 -->
    <el-dialog v-model="supportVisible" :title="$t('技术支持')" width="500px">
      <div class="support-list">
        <div class="support-item">
          <span class="support-ico"><el-icon><Warning /></el-icon></span>
          <div>
            <b>{{ $t('问题反馈') }}</b>
            <small>{{ $t('遇到缺陷或有功能建议，请在 GitHub Issues 中提交，并附上版本号与复现步骤。') }}</small>
            <a :href="ISSUES_URL" target="_blank" rel="noopener noreferrer">{{ ISSUES_URL }}</a>
          </div>
        </div>
        <div class="support-item">
          <span class="support-ico"><el-icon><Connection /></el-icon></span>
          <div>
            <b>{{ $t('开源项目') }}</b>
            <small>{{ $t('开源作者 {name}（{display}）· 基于 {license} 协议开源', { name: AUTHOR_NAME, display: AUTHOR_DISPLAY_NAME, license: LICENSE_NAME }) }}</small>
            <div class="support-links">
              <a :href="AUTHOR_URL" target="_blank" rel="noopener noreferrer">{{ $t('作者主页') }}</a>
              <a :href="REPO_URL" target="_blank" rel="noopener noreferrer">{{ $t('开源仓库') }}</a>
              <a :href="LICENSE_URL" target="_blank" rel="noopener noreferrer">{{ $t('开源协议') }}</a>
            </div>
          </div>
        </div>
        <div class="support-item">
          <span class="support-ico"><el-icon><Service /></el-icon></span>
          <div>
            <b>{{ $t('环境诊断信息') }}</b>
            <small>{{ $t('版本 v{version} · 访问地址 {origin}', { version: APP_VERSION, origin }) }}</small>
            <el-button size="small" style="margin-top: 8px" @click="copyDiagnostics">{{ $t('复制诊断信息') }}</el-button>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button type="primary" @click="supportVisible = false">{{ $t('知道了') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { SUPPORTED_LOCALES, type AppLocale } from '@/i18n'
import {
  Setting,
  Monitor,
  Document,
  Cpu,
  CircleCheck,
  Bell,
  DataAnalysis,
  InfoFilled,
  Moon,
  Sunny,
  Check,
  Refresh,
  RefreshLeft,
  Warning,
  Link,
  Service,
  Connection,
  User,
  Promotion,
  ChatDotRound,
  Share,
} from '@element-plus/icons-vue'
import { useThemeStore } from '@/stores/theme'
import { DEFAULT_SETTINGS, useSettingsStore } from '@/stores/settings'
import { useNotificationStore, type NoticeTone, type NoticeType } from '@/stores/notification'
import { getTemplatePage } from '@/api/services'
import {
  APP_NAME,
  APP_VERSION,
  AUTHOR_DISPLAY_NAME,
  AUTHOR_NAME,
  AUTHOR_URL,
  CHANGELOG_URL,
  CONTRIBUTING_URL,
  CONTRIBUTORS,
  CONTRIBUTORS_TEXT,
  DOC_LINKS,
  GITHUB_OWNER,
  GITHUB_REPO,
  ISSUES_URL,
  LICENSE_NAME,
  LICENSE_URL,
  RELEASES_URL,
  REPO_URL,
} from '@/utils/appMeta'

const { t, locale } = useI18n()
const themeStore = useThemeStore()
const settingsStore = useSettingsStore()
const noticeStore = useNotificationStore()

const settings = settingsStore.settings
const changeLanguage = (language: AppLocale) => {
  settingsStore.setLanguage(language)
}
const saving = computed(() => settingsStore.saving)
const loading = ref(true)

const sections = [
  { key: 'appearance', label: '外观', hint: '主题 · 紧凑 · 动画', icon: Monitor },
  { key: 'production', label: '生产管理', hint: '编号 · 模板 · 报工', icon: Document },
  { key: 'device', label: '设备管理', hint: '心跳 · 温度 · 推送', icon: Cpu },
  { key: 'quality', label: '质量管理', hint: '质检 · 不良 · 追溯', icon: CircleCheck },
  { key: 'notify', label: '通知设置', hint: '告警 · 工单 · 质量', icon: Bell },
  { key: 'data', label: '数据设置', hint: '刷新 · 保留 · 日志', icon: DataAnalysis },
  { key: 'about', label: '关于系统', hint: '版本 · 文档 · 支持', icon: InfoFilled },
]
const activeSection = ref('appearance')

const snapshot = ref('')
const dirty = computed(() => snapshot.value !== '' && snapshot.value !== JSON.stringify(settings))

const refreshSummary = computed(() => {
  const sec = Number(settings.autoRefresh)
  if (!sec) return t('自动刷新已关闭')
  if (sec >= 60) return t('每 {n} 分钟刷新', { n: sec / 60 })
  return t('每 {n} 秒刷新', { n: sec })
})

/* ===== 工艺模板选项 ===== */
const templates = ref<any[]>([])
const templatesLoading = ref(false)
const templateMissing = computed(
  () =>
    settings.defaultTemplate !== null &&
    settings.defaultTemplate !== undefined &&
    Number(settings.defaultTemplate) > 0 &&
    templates.value.length > 0 &&
    !templates.value.some((item) => Number(item.id) === Number(settings.defaultTemplate)),
)

const loadTemplates = async () => {
  templatesLoading.value = true
  try {
    const res: any = await getTemplatePage({ current: 1, size: 200 })
    templates.value = res?.data?.records || []
  } catch {
    templates.value = []
  } finally {
    templatesLoading.value = false
  }
}

/* ===== 保存 / 恢复默认 ===== */
const handleSave = async () => {
  try {
    await settingsStore.saveSettings()
    snapshot.value = JSON.stringify(settings)
    ElMessage.success(t('设置已保存并生效'))
  } catch (e: any) {
    ElMessage.error(e?.message || t('保存设置失败'))
  }
}

const handleResetDefaults = async () => {
  try {
    await ElMessageBox.confirm(
      t('将把外观、生产、设备、质量、通知与数据设置恢复为默认值（主题模式保持不变）。恢复后需点击「保存设置」同步到服务端。'),
      t('恢复默认设置'),
      { type: 'warning', confirmButtonText: t('恢复默认'), cancelButtonText: t('取消') },
    )
    Object.assign(settings, DEFAULT_SETTINGS)
    settingsStore.applyVisualSettings()
    settingsStore.persistLocal()
    ElMessage.info(t('已恢复默认值，点击「保存设置」后持久化生效'))
  } catch {
    /* 用户取消 */
  }
}

/* ===== 通知测试 ===== */
const getTestContent = (): Record<NoticeType, { title: string; message: string; tone: NoticeTone }> => ({
  device: {
    title: t('设备温度超限'),
    message: t('设备 A-01 当前温度 82.5°C，超过阈值 {temp}°C', { temp: settings.tempThreshold }),
    tone: 'error',
  },
  order: {
    title: t('工单状态变更'),
    message: t('工单 WO-DEMO-001 已完成报工审核，状态更新为待质检'),
    tone: 'info',
  },
  quality: {
    title: t('质量异常'),
    message: t('产品 SN-DEMO-001 质检不合格：尺寸超差，请及时处理'),
    tone: 'error',
  },
  system: {
    title: t('系统公告'),
    message: t('这是一条系统测试公告，当前版本 v{version}', { version: APP_VERSION }),
    tone: 'info',
  },
})

const sendTest = (type: NoticeType) => {
  const content = getTestContent()[type]
  const ok = noticeStore.push(type, content.title, content.message, {
    toast: true,
    tone: content.tone,
    dedupeKey: `test-${type}-${Date.now()}`,
    dedupeWindow: 1,
  })
  if (!ok) {
    ElMessage.warning(t('该类通知已关闭，请先开启对应开关后再测试'))
  }
}

/* ===== 关于：检查更新 / 文档 / 支持 ===== */
const updateVisible = ref(false)
const docsVisible = ref(false)
const supportVisible = ref(false)
const updateState = ref<'idle' | 'checking' | 'done' | 'error'>('idle')
const updateLatest = ref('')
const updateMessage = ref('')
const updateUrl = ref('')
const origin = typeof window !== 'undefined' ? window.location.origin : ''

const compareVersion = (a: string, b: string) => {
  const pa = a.replace(/^v/i, '').split(/[.-]/).map((n) => parseInt(n, 10) || 0)
  const pb = b.replace(/^v/i, '').split(/[.-]/).map((n) => parseInt(n, 10) || 0)
  for (let i = 0; i < Math.max(pa.length, pb.length, 3); i++) {
    const diff = (pa[i] || 0) - (pb[i] || 0)
    if (diff !== 0) return diff > 0 ? 1 : -1
  }
  return 0
}

let updateController: AbortController | null = null

const checkUpdate = async () => {
  updateState.value = 'checking'
  updateLatest.value = ''
  updateUrl.value = ''
  updateMessage.value = t('正在连接更新服务器...')
  updateController?.abort()
  const controller = new AbortController()
  updateController = controller
  const timer = window.setTimeout(() => controller.abort(), 8000)
  try {
    const headers = { Accept: 'application/vnd.github+json' }
    let json: any = null
    const releaseRes = await fetch(`https://api.github.com/repos/${GITHUB_OWNER}/${GITHUB_REPO}/releases/latest`, {
      headers,
      signal: controller.signal,
    })
    if (releaseRes.ok) {
      json = await releaseRes.json()
    } else {
      const tagsRes = await fetch(`https://api.github.com/repos/${GITHUB_OWNER}/${GITHUB_REPO}/tags?per_page=1`, {
        headers,
        signal: controller.signal,
      })
      if (tagsRes.ok) {
        const tags = await tagsRes.json()
        if (Array.isArray(tags) && tags[0]) {
          json = { tag_name: tags[0].name, html_url: `${REPO_URL}/releases` }
        }
      }
    }
    if (!json || !json.tag_name) throw new Error('no-release-info')
    const latest = String(json.tag_name).replace(/^v/i, '')
    updateLatest.value = `v${latest}`
    updateUrl.value = json.html_url || `${REPO_URL}/releases`
    updateState.value = 'done'
    if (compareVersion(latest, APP_VERSION) > 0) {
      updateMessage.value = t('发现新版本 v{latest}，当前版本 v{current}，可前往仓库查看更新说明。', { latest, current: APP_VERSION })
    } else {
      updateMessage.value = t('当前已是最新版本（v{version}）。', { version: APP_VERSION })
    }
  } catch (e: any) {
    updateState.value = 'error'
    updateMessage.value =
      e?.name === 'AbortError'
        ? t('连接更新服务器超时，当前版本 v{version}。', { version: APP_VERSION })
        : t('暂无法连接更新服务器（可能无外网访问），当前版本 v{version}。', { version: APP_VERSION })
  } finally {
    window.clearTimeout(timer)
  }
}

const openUpdate = () => {
  updateVisible.value = true
  if (updateState.value === 'idle') checkUpdate()
}

const copyDiagnostics = async () => {
  const en = locale.value === 'en-US'
  const colon = en ? ': ' : '：'
  const open = en ? ' (' : '（'
  const close = en ? ')' : '）'
  const text = [
    `${APP_NAME} v${APP_VERSION}`,
    `${t('开源作者')}${colon}${AUTHOR_NAME}${open}${AUTHOR_DISPLAY_NAME}${close} ${AUTHOR_URL}`,
    `${t('开源仓库')}${colon}${REPO_URL}`,
    `${t('开源协议')}${colon}${LICENSE_NAME}`,
    `${t('地址')}${colon}${origin}`,
    `UA${colon}${typeof navigator !== 'undefined' ? navigator.userAgent : ''}`,
  ].join('\n')
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(t('诊断信息已复制'))
  } catch {
    ElMessage.info(t('版本 v{version} · {origin}', { version: APP_VERSION, origin }))
  }
}

onMounted(async () => {
  loading.value = true
  try {
    await Promise.all([settingsStore.loadSettings(), loadTemplates()])
    snapshot.value = JSON.stringify(settings)
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.settings-container {
  background: transparent;
  min-height: 100%;
  max-width: 1180px;
}

.save-btn {
  height: 36px;
  padding: 0 16px;
  border-radius: var(--radius-md, 10px);
}

/* 语言选择 */
.language-picker {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.language-option {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 3px;
  padding: 12px 14px;
  border: 1px solid var(--border-color);
  border-radius: 12px;
  background: var(--bg-input);
  color: var(--text-secondary);
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.16s ease, box-shadow 0.16s ease, transform 0.16s ease;
}
.language-option:hover {
  border-color: var(--text-muted);
  transform: translateY(-1px);
}
.language-option.active {
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-light);
}
.lang-native {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
}
.language-option small {
  font-size: 11.5px;
  color: var(--text-tertiary);
}

.dirty-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--warning);
  background: var(--warning-light);
  border: 1px solid rgba(245, 158, 11, 0.24);
  padding: 5px 10px;
  border-radius: 999px;
  white-space: nowrap;
}
.dirty-badge i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--warning);
}

.settings-layout {
  display: grid;
  grid-template-columns: 232px minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}

/* ===== 左侧导航 ===== */
.settings-nav {
  position: sticky;
  top: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 10px;
  background: var(--surface-highlight), var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: 16px;
  box-shadow: var(--shadow-sm);
}
.nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border: 1px solid transparent;
  border-radius: 11px;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  text-align: left;
  font: inherit;
  width: 100%;
  transition: background 0.18s ease, color 0.18s ease, border-color 0.18s ease;
}
.nav-item:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}
.nav-item.active {
  background: var(--bg-hover);
  color: var(--text-primary);
  border-color: var(--border-color);
  box-shadow: inset 2px 0 0 var(--accent);
}
.nav-icon {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg-input);
  border: 1px solid var(--border-light);
  color: var(--text-tertiary);
  font-size: 15px;
  flex-shrink: 0;
  transition: color 0.18s ease, background 0.18s ease, border-color 0.18s ease;
}
.nav-item.active .nav-icon {
  color: var(--accent);
  background: var(--accent-light);
  border-color: rgba(59, 130, 246, 0.28);
}
.nav-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.nav-text b {
  font-size: 13px;
  font-weight: 600;
  line-height: 1.3;
}
.nav-text small {
  font-size: 10.5px;
  color: var(--text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.nav-item.active .nav-text small {
  color: var(--text-tertiary);
}
.nav-foot {
  margin-top: 6px;
  padding: 10px 10px 4px;
  border-top: 1px solid var(--border-light);
}
.nav-foot-label {
  font-size: 10.5px;
  color: var(--text-muted);
  letter-spacing: 0.3px;
}
.nav-foot-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 7px;
}
.nav-foot-tags span {
  font-size: 10.5px;
  color: var(--text-tertiary);
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  border-radius: 999px;
  padding: 2px 8px;
  line-height: 1.5;
}

/* ===== 右侧面板 ===== */
.settings-main {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}
.settings-section {
  background: var(--surface-highlight), var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: 16px;
  padding: 20px 22px;
  box-shadow: var(--shadow-sm);
}
.section-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}
.section-head h2 {
  margin: 0;
  font-size: 15px;
  font-weight: 700;
  letter-spacing: 0.2px;
  color: var(--text-primary);
}
.section-head p {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--text-tertiary);
  line-height: 1.55;
}
.section-note {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 10px 12px;
  margin-bottom: 8px;
  border-radius: 10px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  font-size: 12px;
  color: var(--text-tertiary);
  line-height: 1.6;
}
.section-note .el-icon {
  color: var(--accent);
  font-size: 14px;
  margin-top: 2px;
  flex-shrink: 0;
}
.setting-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: 14px 0;
}
.setting-row + .setting-row {
  border-top: 1px solid var(--border-light);
}
.setting-row:last-child {
  padding-bottom: 0;
}
.section-head + .setting-row,
.section-note + .setting-row {
  padding-top: 2px;
}
.setting-info {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.setting-label {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--text-primary);
  line-height: 1.4;
}
.setting-desc {
  font-size: 12px;
  color: var(--text-tertiary);
  line-height: 1.6;
}
.setting-control {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 8px;
}
.control-unit {
  font-size: 12px;
  color: var(--text-muted);
  width: 20px;
}
.test-btns {
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 6px;
  max-width: 360px;
}

/* ===== 主题选择 ===== */
.theme-picker {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.theme-option {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--border-color);
  border-radius: 14px;
  background: var(--bg-input);
  cursor: pointer;
  text-align: left;
  font: inherit;
  transition: border-color 0.18s ease, box-shadow 0.18s ease, transform 0.18s ease;
}
.theme-option:hover {
  border-color: var(--text-muted);
  transform: translateY(-1px);
}
.theme-option.active {
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-light);
}
.theme-option-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.theme-option-meta > span {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
}
.theme-option-meta em {
  font-style: normal;
  font-size: 11.5px;
  color: var(--text-tertiary);
  line-height: 1.5;
}
.theme-check {
  position: absolute;
  top: 10px;
  right: 10px;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--accent);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
}
.theme-preview {
  height: 92px;
  border-radius: 10px;
  display: flex;
  overflow: hidden;
  border: 1px solid var(--border-light);
}
.theme-preview .tp-side {
  width: 24%;
  border-right: 1px solid transparent;
}
.theme-preview .tp-main {
  flex: 1;
  padding: 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.theme-preview .tp-bar {
  height: 7px;
  width: 55%;
  border-radius: 4px;
}
.theme-preview .tp-bar.short {
  width: 32%;
}
.theme-preview .tp-cards {
  display: flex;
  gap: 6px;
  margin-top: 2px;
}
.theme-preview .tp-cards i {
  flex: 1;
  height: 32px;
  border-radius: 5px;
  border: 1px solid transparent;
}
.dark-preview {
  background: #0b0c0e;
}
.dark-preview .tp-side {
  background: #0e0f11;
  border-right-color: #1c1e22;
}
.dark-preview .tp-bar {
  background: #272a30;
}
.dark-preview .tp-cards i {
  background: #131417;
  border-color: #1c1e22;
}
.dark-preview .tp-cards i:first-child {
  border-color: #3b82f6;
}
.light-preview {
  background: #f4f5f6;
}
.light-preview .tp-side {
  background: #ffffff;
  border-right-color: #eef0f2;
}
.light-preview .tp-bar {
  background: #d9dbe1;
}
.light-preview .tp-cards i {
  background: #ffffff;
  border-color: #e4e5e9;
}
.light-preview .tp-cards i:first-child {
  border-color: #3b82f6;
}

/* ===== 关于 ===== */
.about-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding-bottom: 16px;
  margin-bottom: 16px;
  border-bottom: 1px solid var(--border-light);
}
.about-brand {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}
.about-mark {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--accent-light);
  color: var(--accent);
  border: 1px solid rgba(59, 130, 246, 0.25);
  font-size: 20px;
  flex-shrink: 0;
}
.about-brand b {
  display: block;
  font-size: 16px;
  color: var(--text-primary);
  letter-spacing: 0.2px;
}
.about-brand small {
  font-size: 12px;
  color: var(--text-tertiary);
}
.about-ver {
  font-size: 12px;
  font-weight: 700;
  color: var(--accent);
  background: var(--accent-light);
  border: 1px solid rgba(59, 130, 246, 0.22);
  padding: 5px 11px;
  border-radius: 999px;
  white-space: nowrap;
}
.about-badges {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 8px;
}
.about-license {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--success);
  background: var(--success-light);
  border: 1px solid rgba(16, 185, 129, 0.24);
  padding: 5px 10px;
  border-radius: 999px;
  text-decoration: none;
  white-space: nowrap;
  transition: border-color 0.16s ease;
}
.about-license:hover {
  border-color: var(--success);
}

.open-source-card {
  padding: 14px;
  margin-bottom: 16px;
  border: 1px solid var(--border-light);
  border-radius: 13px;
  background: var(--bg-input);
}
.open-source-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
}
.open-source-title {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 13px;
  font-weight: 700;
  color: var(--text-primary);
}
.open-source-title .el-icon {
  color: var(--accent);
  font-size: 15px;
}
.open-source-tag {
  font-size: 10.5px;
  color: var(--text-tertiary);
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  padding: 3px 8px;
  border-radius: 999px;
  letter-spacing: 0.2px;
  white-space: nowrap;
}
.open-source-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}
.os-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
  padding: 11px 12px;
  border: 1px solid var(--border-light);
  border-radius: 11px;
  background: var(--bg-card);
  text-decoration: none;
  color: inherit;
  transition: border-color 0.16s ease, transform 0.16s ease, background 0.16s ease;
}
a.os-item:hover {
  border-color: var(--accent);
  transform: translateY(-1px);
  background: var(--bg-hover);
}
.os-label {
  font-size: 11px;
  color: var(--text-muted);
  letter-spacing: 0.2px;
}
.os-value {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  line-height: 1.4;
  word-break: break-word;
}
.os-value em {
  font-style: normal;
  font-size: 11px;
  font-weight: 500;
  color: var(--text-tertiary);
  background: var(--bg-hover);
  border-radius: 999px;
  padding: 1px 7px;
}
.os-link {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 11.5px;
  color: var(--accent);
  line-height: 1.5;
  word-break: break-all;
}
.os-item--static .os-link {
  color: var(--text-tertiary);
}
.contributor-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.contributor-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 2px 8px 2px 3px;
  border: 1px solid var(--border-light);
  border-radius: 999px;
  background: var(--bg-hover);
  color: var(--text-primary);
  font-size: 12px;
  font-weight: 600;
  line-height: 1.4;
  text-decoration: none;
  transition: border-color 0.16s ease, background 0.16s ease, color 0.16s ease;
}
.contributor-chip:hover {
  border-color: var(--accent);
  background: var(--accent-light);
  color: var(--accent);
}
.contributor-chip:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}
.contributor-chip img {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
  background: var(--bg-card);
}
.os-link .el-icon {
  font-size: 12px;
  flex-shrink: 0;
}
.os-links {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
}
.os-links a {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 10px;
  border-radius: 8px;
  border: 1px solid var(--border-light);
  background: var(--bg-card);
  color: var(--text-secondary);
  font-size: 11.5px;
  text-decoration: none;
  transition: color 0.16s ease, border-color 0.16s ease, background 0.16s ease;
}
.os-links a:hover {
  color: var(--accent);
  border-color: rgba(59, 130, 246, 0.4);
  background: var(--accent-light);
}
.os-links a .el-icon {
  font-size: 13px;
}

.about-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.about-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 11px 12px;
  border: 1px solid var(--border-light);
  border-radius: 11px;
  background: var(--bg-input);
}
.about-label {
  font-size: 11px;
  color: var(--text-muted);
  letter-spacing: 0.2px;
}
.about-value {
  font-size: 12.5px;
  color: var(--text-secondary);
  font-weight: 500;
  line-height: 1.5;
}
.about-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  padding-top: 16px;
  border-top: 1px solid var(--border-light);
}

/* ===== 弹窗内容 ===== */
.update-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.update-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--bg-input);
  border: 1px solid var(--border-light);
  font-size: 13px;
  color: var(--text-secondary);
}
.update-row b {
  color: var(--text-primary);
  font-size: 13.5px;
}
.update-result {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--bg-hover);
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--text-secondary);
}
.update-result .el-icon {
  font-size: 15px;
  margin-top: 2px;
  flex-shrink: 0;
}
.update-result.done .el-icon {
  color: var(--success);
}
.update-result.error .el-icon {
  color: var(--warning);
}
.update-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12.5px;
  color: var(--accent);
  text-decoration: none;
}
.update-link:hover {
  text-decoration: underline;
}
.dialog-tip {
  margin: 0 0 12px;
  font-size: 12.5px;
  color: var(--text-tertiary);
}
.doc-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.doc-link {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 11px;
  border: 1px solid var(--border-light);
  background: var(--bg-input);
  text-decoration: none;
  transition: border-color 0.16s ease, background 0.16s ease;
}
.doc-link:hover {
  border-color: var(--accent);
  background: var(--bg-hover);
}
.doc-link b {
  display: block;
  font-size: 13px;
  color: var(--text-primary);
  font-weight: 600;
}
.doc-link small {
  display: block;
  margin-top: 3px;
  font-size: 11.5px;
  color: var(--text-tertiary);
  line-height: 1.5;
}
.doc-link > .el-icon {
  color: var(--text-muted);
  flex-shrink: 0;
}
.support-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.support-item {
  display: flex;
  gap: 12px;
  padding: 12px;
  border-radius: 12px;
  border: 1px solid var(--border-light);
  background: var(--bg-input);
}
.support-ico {
  width: 32px;
  height: 32px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--accent-light);
  color: var(--accent);
  font-size: 15px;
  flex-shrink: 0;
}
.support-item b {
  display: block;
  font-size: 13px;
  color: var(--text-primary);
  margin-bottom: 4px;
}
.support-item small {
  display: block;
  font-size: 12px;
  color: var(--text-tertiary);
  line-height: 1.6;
}
.support-item a {
  display: inline-block;
  margin-top: 6px;
  font-size: 12px;
  color: var(--accent);
  text-decoration: none;
  word-break: break-all;
}
.support-item a:hover {
  text-decoration: underline;
}

html.light .settings-section {
  box-shadow: var(--shadow-sm);
}

@media (max-width: 900px) {
  .settings-layout {
    grid-template-columns: 1fr;
  }
  .settings-nav {
    position: static;
    flex-direction: row;
    overflow-x: auto;
    padding: 8px;
  }
  .nav-item {
    flex: 0 0 auto;
    width: auto;
  }
  .nav-text small {
    display: none;
  }
  .nav-foot {
    display: none;
  }
}

.support-links {
  display: flex;
  flex-wrap: wrap;
  gap: 5px 12px;
  margin-top: 6px;
}
.support-links a {
  display: inline-block;
  margin-top: 0;
  font-size: 12px;
  color: var(--accent);
  text-decoration: none;
  word-break: normal;
}
.support-links a:hover {
  text-decoration: underline;
}

@media (max-width: 640px) {
  .theme-picker,
  .about-grid,
  .open-source-grid {
    grid-template-columns: 1fr;
  }
  .open-source-head {
    flex-direction: column;
    align-items: flex-start;
  }
  .about-badges {
    justify-content: flex-start;
  }
  .setting-row {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
  }
  .setting-control {
    width: 100%;
    flex-wrap: wrap;
  }
  .test-btns {
    justify-content: flex-start;
    max-width: none;
  }
  .about-hero {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
