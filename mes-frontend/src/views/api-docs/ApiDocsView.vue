<template>
  <div class="page-wrapper api-docs-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Document /></el-icon>
          <h1>{{ $t('API 文档') }}</h1>
        </div>
        <p class="page-desc">{{ $t('通过网关聚合各微服务 OpenAPI 文档，统一查看全部 REST 接口') }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="loading" @click="load"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
      </div>
    </div>

    <div v-if="failedServices.length" class="service-warning">
      <el-alert type="warning" :closable="false" show-icon :title="$t('部分服务暂时不可用：{services}', { services: failedServices.join(', ') })" />
    </div>

    <div class="filter-bar">
      <el-input v-model="keyword" :placeholder="$t('搜索路径 / 摘要 / 标签')" clearable style="max-width: 320px">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-select v-model="methodFilter" clearable :placeholder="$t('请求方法')" style="width: 130px">
        <el-option v-for="m in methods" :key="m" :label="m" :value="m" />
      </el-select>
      <el-tag effect="plain">{{ $t('共 {n} 个接口', { n: filteredOperations.length }) }}</el-tag>
    </div>

    <div v-loading="loading" class="docs-content">
      <el-empty v-if="!loading && !filteredOperations.length" :description="$t('暂无匹配的接口')" />
      <el-card v-for="group in groupedOperations" :key="group.tag" shadow="never" class="docs-group">
        <template #header>
          <div class="group-header">
            <span>{{ group.tag }}</span>
            <el-tag size="small" effect="plain">{{ group.items.length }}</el-tag>
          </div>
        </template>
        <div v-for="op in group.items" :key="op.method + op.path + op.summary" class="op-row">
          <span :class="['method-badge', `method-${op.method.toLowerCase()}`]">{{ op.method }}</span>
          <div class="op-main">
            <div class="op-path">{{ op.path }}</div>
            <div class="op-summary">{{ op.summary || '-' }}</div>
            <div v-if="op.parameters.length" class="op-meta">{{ $t('参数') }}: {{ op.parameters.join(', ') }}</div>
          </div>
        </div>
      </el-card>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Document, Refresh, Search } from '@element-plus/icons-vue'
import request from '@/api'

interface OperationRow {
  method: string
  path: string
  summary: string
  tags: string[]
  parameters: string[]
}

const { t } = useI18n()
const loading = ref(false)
const keyword = ref('')
const methodFilter = ref('')
const methods = ['GET', 'POST', 'PUT', 'DELETE', 'PATCH']
const operations = ref<OperationRow[]>([])
const failedServices = ref<string[]>([])

const load = async () => {
  loading.value = true
  try {
    const res: any = await request({ url: '/api/openapi', method: 'get' })
    const doc = res?.data || res || {}
    failedServices.value = Array.isArray(doc.failedServices) ? doc.failedServices : []
    const rows: OperationRow[] = []
    const paths = doc.paths || {}
    for (const [path, methods] of Object.entries<any>(paths)) {
      for (const method of Object.keys(methods || {})) {
        const op = methods[method] || {}
        rows.push({
          method: method.toUpperCase(),
          path,
          summary: op.summary || op.description || '',
          tags: Array.isArray(op.tags) && op.tags.length ? op.tags : ['default'],
          parameters: Array.isArray(op.parameters)
            ? op.parameters.map((p: any) => p.name || p.$ref || '').filter(Boolean).slice(0, 6)
            : [],
        })
      }
    }
    operations.value = rows.sort((a, b) => a.path.localeCompare(b.path))
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('加载 API 文档失败'))
  } finally {
    loading.value = false
  }
}

const filteredOperations = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return operations.value.filter(op => {
    if (methodFilter.value && op.method !== methodFilter.value) return false
    if (!kw) return true
    return op.path.toLowerCase().includes(kw)
      || op.summary.toLowerCase().includes(kw)
      || op.tags.some(tag => tag.toLowerCase().includes(kw))
  })
})

const groupedOperations = computed(() => {
  const map = new Map<string, OperationRow[]>()
  for (const op of filteredOperations.value) {
    for (const tag of op.tags) {
      if (!map.has(tag)) map.set(tag, [])
      map.get(tag)!.push(op)
    }
  }
  return Array.from(map.entries())
    .map(([tag, items]) => ({ tag, items }))
    .sort((a, b) => a.tag.localeCompare(b.tag))
})

onMounted(load)
</script>

<style scoped>
.api-docs-page { display: flex; flex-direction: column; gap: 16px; }
.service-warning { margin-bottom: 4px; }
.filter-bar { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
.docs-content { display: flex; flex-direction: column; gap: 14px; min-height: 200px; }
.docs-group :deep(.el-card__header) { padding: 12px 16px; }
.docs-group :deep(.el-card__body) { padding: 0 16px; }
.group-header { display: flex; align-items: center; justify-content: space-between; font-weight: 600; color: var(--text-primary); }
.op-row { display: flex; gap: 12px; padding: 10px 0; border-bottom: 1px solid var(--border-light); }
.op-row:last-child { border-bottom: none; }
.method-badge { min-width: 64px; height: 24px; border-radius: 6px; font-size: 11px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; color: #fff; padding: 0 8px; flex-shrink: 0; }
.method-get { background: #10b981; }
.method-post { background: #3b82f6; }
.method-put { background: #f59e0b; }
.method-delete { background: #ef4444; }
.method-patch { background: #8b5cf6; }
.op-main { min-width: 0; }
.op-path { font-family: Consolas, monospace; font-size: 13px; font-weight: 600; color: var(--text-primary); word-break: break-all; }
.op-summary { font-size: 12.5px; color: var(--text-secondary); margin-top: 2px; }
.op-meta { font-size: 11.5px; color: var(--text-muted); margin-top: 2px; }
</style>
