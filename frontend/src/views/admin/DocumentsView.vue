<template>
  <div class="gbt-page">
    <AdminPageHeader title="知识库文档" subtitle="上传文档后自动解析并加入知识库 · 处理进度一目了然">
      <template #actions>
        <el-input
          v-model="keyword"
          class="search-input"
          placeholder="搜索文档名 / 文件名 / 集合"
          clearable
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button type="primary" @click="openUpload">
          <el-icon><Upload /></el-icon>
          上传文档
        </el-button>
      </template>
    </AdminPageHeader>

    <div class="gbt-stat-grid">
      <StatCard label="文档总数" code="TOTAL" :value="docs.length" suffix="份" />
      <StatCard label="入库成功" code="SUCCESS" :value="successCount" suffix="份" accent="lime" />
      <StatCard label="处理中" code="PROCESSING" :value="processingCount" suffix="份" accent="orange" />
      <StatCard label="入库失败" code="FAILED" :value="failedCount" suffix="份" accent="red" />
    </div>

    <section class="gbt-content-card list-card">
      <div class="gbt-toolbar">
        <el-radio-group v-model="filterMode">
          <el-radio-button value="all">全部</el-radio-button>
          <el-radio-button value="success">成功</el-radio-button>
          <el-radio-button value="processing">处理中</el-radio-button>
          <el-radio-button value="failed">失败</el-radio-button>
        </el-radio-group>
        <div class="toolbar-spacer"></div>
        <span class="toolbar-note">共 {{ visibleDocs.length }} 份文档</span>
      </div>

      <el-table v-loading="loading" :data="visibleDocs" row-key="id" class="doc-table">
        <el-table-column label="文档" min-width="300">
          <template #default="{ row }">
            <div class="doc-title">{{ row.title }}</div>
            <div class="doc-file">{{ row.fileName }}</div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="82">
          <template #default="{ row }">
            <span class="doc-type">{{ (row.fileType || '—').toUpperCase() }}</span>
          </template>
        </el-table-column>
        <el-table-column label="知识库集合" width="150">
          <template #default="{ row }">
            <span class="collection-chip">{{ row.collectionName || 'gamebug_spec' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="112">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="light" size="small">
              {{ statusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="分块数" width="88">
          <template #default="{ row }">
            <span class="mono muted">{{ row.chunkCount || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="上传时间" width="150">
          <template #default="{ row }">
            <span class="mono muted">{{ formatTime(row.createTime) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="72" fixed="right">
          <template #default="{ row }">
            <el-button text size="small" type="primary" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无文档" />
        </template>
      </el-table>
    </section>

    <el-dialog
      v-model="uploadVisible"
      width="min(620px, 94vw)"
      top="8vh"
      destroy-on-close
      :close-on-click-modal="false"
    >
      <div class="doc-dialog">
        <header class="dialog-head">
          <div class="dialog-icon"><el-icon><Upload /></el-icon></div>
          <div>
            <span class="gbt-eyebrow">DOCUMENT INGEST</span>
            <h2>上传知识库文档</h2>
          </div>
          <el-button text circle class="dialog-close" @click="uploadVisible = false">
            <el-icon><Close /></el-icon>
          </el-button>
        </header>

        <div class="dialog-body">
          <el-upload
            drag
            :auto-upload="false"
            :show-file-list="false"
            accept=".pdf,.docx,.md,.txt"
            :on-change="onFileChange"
            class="doc-upload"
          >
            <div class="upload-inner">
              <el-icon class="upload-icon"><UploadFilled /></el-icon>
              <strong>拖拽文档到这里，或点击选择文件</strong>
              <small>支持 PDF / DOCX / MD / TXT，单个文件不超过 50MB</small>
            </div>
          </el-upload>

          <div v-if="selectedFile" class="selected-file">
            <div class="file-icon">{{ fileExt(selectedFile.name) }}</div>
            <div class="file-meta">
              <strong>{{ selectedFile.name }}</strong>
              <small>{{ formatSize(selectedFile.size) }}</small>
            </div>
            <el-button text type="danger" @click="selectedFile = null">
              <el-icon><Close /></el-icon>
            </el-button>
          </div>

          <div class="target-collection">
            <span>目标知识库集合</span>
            <strong>gamebug_spec</strong>
            <em>当前默认知识库</em>
          </div>
          <p class="upload-note">上传后将自动解析文档并加入知识库，处理完成后可在列表中查看分块数量。</p>
        </div>

        <footer class="dialog-foot">
          <span class="dialog-note">单文件 ≤ 50MB · 解析入库可能需要十几秒</span>
          <el-button @click="uploadVisible = false">取消</el-button>
          <el-button type="primary" :loading="uploading" :disabled="!selectedFile" @click="submitUpload">
            {{ uploading ? '解析入库中…' : '开始上传' }}
          </el-button>
        </footer>
      </div>
    </el-dialog>

    <el-dialog v-model="detailVisible" width="min(620px, 94vw)" top="8vh" destroy-on-close>
      <div v-if="detail" class="doc-dialog">
        <header class="dialog-head">
          <div class="dialog-icon file-type-icon">{{ (detail.fileType || 'DOC').toUpperCase() }}</div>
          <div>
            <span class="gbt-eyebrow">DOCUMENT DETAIL</span>
            <h2>{{ detail.title }}</h2>
          </div>
          <el-button text circle class="dialog-close" @click="detailVisible = false">
            <el-icon><Close /></el-icon>
          </el-button>
        </header>
        <div class="dialog-body">
          <div class="detail-banner">
            <div class="file-icon">{{ (detail.fileType || 'DOC').toUpperCase() }}</div>
            <div>
              <h3>{{ detail.title }}</h3>
              <p>{{ detail.fileName }} · {{ formatSize(detail.fileSize) }}</p>
            </div>
          </div>
          <div class="detail-grid">
            <div class="detail-item"><span>文档 ID</span><strong>{{ detail.id }}</strong></div>
            <div class="detail-item"><span>文件类型</span><strong>{{ (detail.fileType || '—').toUpperCase() }}</strong></div>
            <div class="detail-item"><span>所属知识库</span><strong>{{ detail.collectionName }}</strong></div>
            <div class="detail-item"><span>入库状态</span><strong>{{ statusText(detail.status) }}</strong></div>
            <div class="detail-item"><span>分块数量</span><strong>{{ detail.chunkCount || '—' }}</strong></div>
            <div class="detail-item"><span>上传时间</span><strong>{{ formatTime(detail.createTime) }}</strong></div>
          </div>
          <div class="detail-note" :class="statusClass(detail.status)">
            {{ statusHint(detail.status) }}
          </div>
        </div>
        <footer class="dialog-foot">
          <span class="dialog-note">文件直链由 OSS 提供，点击下载原文</span>
          <el-button @click="detailVisible = false">关闭</el-button>
          <el-button type="primary" @click="downloadFile(detail.fileUrl)">
            <el-icon><Download /></el-icon>
            下载文档
          </el-button>
        </footer>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, type UploadFile } from 'element-plus'
import { Close, Download, Search, Upload, UploadFilled } from '@element-plus/icons-vue'
import AdminPageHeader from '@/components/AdminPageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import { getDocument, listDocuments, uploadDocument } from '@/api/documents'
import { errorMessage } from '@/api/http'
import type { KnowledgeDocument } from '@/api/types'

const docs = ref<KnowledgeDocument[]>([])
const loading = ref(false)
const keyword = ref('')
const filterMode = ref<'all' | 'success' | 'processing' | 'failed'>('all')

const uploadVisible = ref(false)
const selectedFile = ref<File | null>(null)
const uploading = ref(false)
const detailVisible = ref(false)
const detail = ref<KnowledgeDocument | null>(null)

const successCount = computed(() => docs.value.filter((item) => item.status === 1).length)
const processingCount = computed(() => docs.value.filter((item) => item.status === 0).length)
const failedCount = computed(() => docs.value.filter((item) => item.status === 2).length)

const visibleDocs = computed(() => {
  const query = keyword.value.trim().toLowerCase()
  return docs.value.filter((item) => {
    if (filterMode.value === 'success' && item.status !== 1) return false
    if (filterMode.value === 'processing' && item.status !== 0) return false
    if (filterMode.value === 'failed' && item.status !== 2) return false
    if (query && !`${item.title} ${item.fileName} ${item.collectionName}`.toLowerCase().includes(query)) return false
    return true
  })
})

function statusText(status: number): string {
  return status === 1 ? '入库成功' : status === 0 ? '处理中' : '入库失败'
}
function statusType(status: number): 'success' | 'warning' | 'danger' {
  return status === 1 ? 'success' : status === 0 ? 'warning' : 'danger'
}
function statusClass(status: number): string {
  return status === 1 ? 'success' : status === 0 ? 'processing' : 'failed'
}
function statusHint(status: number): string {
  if (status === 1) return '该文档已成功加入知识库，可在 AI 复审助手中被检索到。'
  if (status === 0) return '文档正在解析处理中，完成后会自动加入知识库。'
  return '该文档处理失败，请重新上传或检查文件格式。'
}

function formatTime(value?: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 16)
}

function formatSize(bytes?: number | null): string {
  if (!bytes) return '—'
  if (bytes >= 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`
  return `${Math.max(1, Math.round(bytes / 1024))} KB`
}

function fileExt(name: string): string {
  return (name.split('.').pop() || 'FILE').toUpperCase()
}

async function loadDocs() {
  loading.value = true
  try {
    docs.value = await listDocuments()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    loading.value = false
  }
}

function openUpload() {
  selectedFile.value = null
  uploadVisible.value = true
}

function onFileChange(uploadFile: UploadFile) {
  const raw = uploadFile.raw
  if (!raw) return
  if (raw.size > 50 * 1024 * 1024) {
    ElMessage.warning('文件超过 50MB，请压缩后重试')
    return
  }
  const ext = (raw.name.split('.').pop() || '').toLowerCase()
  if (!['pdf', 'docx', 'md', 'txt'].includes(ext)) {
    ElMessage.warning('仅支持 PDF / DOCX / MD / TXT 文件')
    return
  }
  selectedFile.value = raw
}

async function submitUpload() {
  if (!selectedFile.value || uploading.value) return
  uploading.value = true
  try {
    await uploadDocument(selectedFile.value)
    ElMessage.success('文档已上传并完成入库')
    uploadVisible.value = false
    selectedFile.value = null
    await loadDocs()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    uploading.value = false
  }
}

async function openDetail(row: KnowledgeDocument) {
  try {
    detail.value = await getDocument(row.id)
    detailVisible.value = true
  } catch (error) {
    ElMessage.error(errorMessage(error))
  }
}

function downloadFile(url: string) {
  if (!url) {
    ElMessage.warning('该文档暂无可下载的文件地址')
    return
  }
  window.open(url, '_blank', 'noopener,noreferrer')
}

onMounted(loadDocs)
</script>

<style scoped>
.list-card {
  padding: 16px 20px 18px;
}
.doc-table {
  margin-top: 6px;
}
.doc-title {
  overflow: hidden;
  color: var(--gbt-ink);
  font-size: 13px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.doc-file {
  margin-top: 5px;
  color: var(--gbt-faint);
  font-size: 9.5px;
}
.doc-type {
  color: var(--gbt-muted);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
}
.collection-chip {
  display: inline-flex;
  padding: 4px 8px;
  border: 1px solid rgba(14, 124, 134, 0.16);
  border-radius: 6px;
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.05);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
}
.mono {
  font-family: var(--gbt-font-mono);
  font-size: 9.5px;
}
.muted {
  color: var(--gbt-muted);
}
.doc-dialog {
  background: #fff;
}
.dialog-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 19px 24px;
  border-bottom: 1px solid var(--gbt-line-soft);
  background: linear-gradient(180deg, #fbfdfe, #fff);
}
.dialog-icon {
  width: 38px;
  height: 38px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 10px;
  color: #fff;
  background: linear-gradient(135deg, #0e7c86, #19a0a8);
  font-family: var(--gbt-font-mono);
  font-size: 11px;
}
.dialog-head h2 {
  max-width: 430px;
  margin: 3px 0 0;
  overflow: hidden;
  font-family: var(--gbt-font-display);
  font-size: 21px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dialog-close {
  margin-left: auto;
}
.dialog-body {
  padding: 22px 24px;
}
.upload-inner {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}
.upload-inner .upload-icon {
  color: var(--gbt-brand);
  font-size: 24px;
}
.upload-inner strong {
  color: var(--gbt-text);
  font-size: 12px;
  font-weight: 500;
}
.upload-inner small {
  color: var(--gbt-faint);
  font-size: 9.5px;
}
.doc-upload :deep(.el-upload) {
  width: 100%;
}
.doc-upload :deep(.el-upload-dragger) {
  width: 100%;
  padding: 26px 20px;
  border: 1px dashed rgba(14, 124, 134, 0.26);
  border-radius: 12px;
  background: rgba(14, 124, 134, 0.025);
}
.doc-upload :deep(.el-upload-dragger:hover) {
  border-color: rgba(14, 124, 134, 0.5);
}
.selected-file {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 12px;
  padding: 11px 13px;
  border: 1px solid var(--gbt-line);
  border-radius: 9px;
  background: #f8fafd;
}
.file-icon {
  width: 34px;
  height: 34px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 8px;
  color: #fff;
  background: linear-gradient(135deg, #0e7c86, #19a0a8);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
}
.file-meta {
  flex: 1;
  min-width: 0;
}
.file-meta strong {
  display: block;
  overflow: hidden;
  color: var(--gbt-text);
  font-size: 11.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.file-meta small {
  display: block;
  margin-top: 3px;
  color: var(--gbt-faint);
  font-size: 9.5px;
}
.target-collection {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 17px;
  color: var(--gbt-muted);
  font-size: 10.5px;
}
.target-collection strong {
  padding: 4px 8px;
  border: 1px solid rgba(14, 124, 134, 0.16);
  border-radius: 6px;
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.05);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
  font-weight: 500;
}
.target-collection em {
  color: var(--gbt-faint);
  font-size: 9px;
  font-style: normal;
}
.upload-note {
  margin: 10px 0 0;
  color: var(--gbt-faint);
  font-size: 9.5px;
  line-height: 1.7;
}
.dialog-foot {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 15px 24px;
  border-top: 1px solid var(--gbt-line-soft);
  background: #fbfdfe;
}
.dialog-note {
  flex: 1;
  color: var(--gbt-faint);
  font-size: 9.5px;
}
.file-type-icon {
  font-size: 10px;
}
.detail-banner {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 15px 16px;
  border: 1px solid rgba(14, 124, 134, 0.18);
  border-radius: 11px;
  background: linear-gradient(120deg, rgba(14, 124, 134, 0.07), rgba(14, 124, 134, 0.01));
}
.detail-banner .file-icon {
  width: 44px;
  height: 44px;
}
.detail-banner h3 {
  margin: 0 0 4px;
  font-family: var(--gbt-font-display);
  font-size: 18px;
}
.detail-banner p {
  margin: 0;
  color: var(--gbt-muted);
  font-size: 10px;
}
.detail-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 9px;
  margin-top: 13px;
}
.detail-item {
  padding: 10px 12px;
  border: 1px solid var(--gbt-line-soft);
  border-radius: 8px;
  background: #f7fafc;
}
.detail-item span {
  display: block;
  color: var(--gbt-faint);
  font-size: 9px;
}
.detail-item strong {
  display: block;
  margin-top: 4px;
  color: var(--gbt-text);
  font-size: 11.5px;
  font-weight: 500;
}
.detail-note {
  margin-top: 15px;
  padding: 12px 13px;
  border-radius: 8px;
  font-size: 10px;
  line-height: 1.7;
}
.detail-note.success {
  color: #486d13;
  background: rgba(91, 140, 26, 0.06);
}
.detail-note.processing {
  color: #9a5d0a;
  background: rgba(217, 119, 6, 0.06);
}
.detail-note.failed {
  color: #a6333f;
  background: rgba(217, 74, 90, 0.06);
}
@media (max-width: 720px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
  .dialog-foot {
    flex-wrap: wrap;
  }
  .dialog-note {
    flex-basis: 100%;
  }
}
</style>
