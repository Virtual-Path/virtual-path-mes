<template>
  <div class="page-wrapper kb-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Reading /></el-icon>
          <h1>{{ $t('知识库管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('维护 AI 知识库文档；长文档会自动分块摄入以提升检索命中率') }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="loading" @click="loadDocuments"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
      </div>
    </div>

    <div class="kb-grid">
      <el-card shadow="never">
        <template #header><b>{{ $t('新增 / 摄入文档') }}</b></template>
        <el-form label-position="top">
          <el-form-item :label="$t('文档标题')" required>
            <el-input v-model="form.title" maxlength="120" :placeholder="$t('如 CNC 主轴维护手册')" />
          </el-form-item>
          <el-form-item :label="$t('分类')">
            <el-input v-model="form.category" maxlength="50" :placeholder="$t('如 设备手册')" />
          </el-form-item>
          <el-form-item :label="$t('文档内容')" required>
            <el-input v-model="form.content" type="textarea" :rows="10" maxlength="30000" show-word-limit :placeholder="$t('粘贴纯文本内容，系统自动按段落分块')" />
          </el-form-item>
          <el-button type="primary" :loading="submitting" @click="handleIngest">
            <el-icon><Upload /></el-icon>{{ $t('摄入知识库') }}
          </el-button>
        </el-form>
      </el-card>

      <el-card shadow="never">
        <template #header>
          <div class="kb-header">
            <b>{{ $t('知识库文档') }}（{{ documents.length }}）</b>
            <el-input v-model="keyword" :placeholder="$t('搜索标题 / 分类')" clearable style="width: 220px" />
          </div>
        </template>
        <el-table v-loading="loading" :data="filteredDocuments" row-key="id" max-height="560" style="width: 100%" :empty-text="$t('暂无文档')">
          <el-table-column prop="title" :label="$t('文档标题')" min-width="220" show-overflow-tooltip />
          <el-table-column prop="category" :label="$t('分类')" width="130" />
          <el-table-column :label="$t('来源')" width="100" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="row.custom ? 'success' : 'info'">{{ row.custom ? $t('自定义') : $t('内置') }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="content_length" :label="$t('字符数')" width="90" align="right" />
          <el-table-column :label="$t('操作')" width="100" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.custom" link type="danger" size="small" @click="handleDelete(row)">{{ $t('删除') }}</el-button>
              <span v-else class="muted">-</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Reading, Refresh, Upload } from '@element-plus/icons-vue'
import { getKbDocuments, ingestKbDocument, deleteKbDocument } from '@/api/services'

const { t } = useI18n()
const loading = ref(false)
const submitting = ref(false)
const keyword = ref('')
const documents = ref<any[]>([])
const form = ref({ title: '', category: '设备手册', content: '' })
const filteredDocuments = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return documents.value
  return documents.value.filter(d =>
    String(d.title || '').toLowerCase().includes(kw) || String(d.category || '').toLowerCase().includes(kw))
})

const loadDocuments = async () => {
  loading.value = true
  try {
    const res: any = await getKbDocuments()
    documents.value = res?.documents || res?.data?.documents || []
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('加载知识库文档失败'))
  } finally {
    loading.value = false
  }
}

const handleIngest = async () => {
  if (!form.value.title.trim() || !form.value.content.trim()) {
    ElMessage.warning(t('请填写文档标题和内容'))
    return
  }
  submitting.value = true
  try {
    const res: any = await ingestKbDocument({
      title: form.value.title.trim(),
      category: form.value.category.trim() || '通用文档',
      content: form.value.content,
    })
    const chunks = res?.chunks || res?.data?.chunks || 1
    ElMessage.success(t('文档已摄入（{n} 个分块）', { n: chunks }))
    form.value = { title: '', category: '设备手册', content: '' }
    await loadDocuments()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.response?.data?.detail || e?.message || t('摄入文档失败'))
  } finally {
    submitting.value = false
  }
}

const handleDelete = (row: any) => {
  ElMessageBox.confirm(t('确定删除自定义文档“{title}”吗？', { title: row.title }), t('删除文档'), {
    type: 'warning', confirmButtonText: t('删除'), cancelButtonText: t('取消'),
  }).then(async () => {
    try {
      await deleteKbDocument(row.id)
      ElMessage.success(t('文档已删除'))
      await loadDocuments()
    } catch (e: any) {
      ElMessage.error(e?.response?.data?.message || e?.response?.data?.detail || e?.message || t('删除文档失败'))
    }
  }).catch(() => {})
}

onMounted(loadDocuments)
</script>

<style scoped>
.kb-page { display: flex; flex-direction: column; gap: 16px; }
.kb-grid { display: grid; grid-template-columns: minmax(300px, 0.9fr) minmax(0, 1.4fr); gap: 16px; align-items: start; }
.kb-header { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.muted { color: var(--text-muted); }
@media (max-width: 1000px) { .kb-grid { grid-template-columns: 1fr; } }
</style>
