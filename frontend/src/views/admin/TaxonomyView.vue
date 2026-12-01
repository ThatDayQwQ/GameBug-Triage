<template>
  <div class="gbt-page">
    <AdminPageHeader title="分类体系" subtitle="9 个领域 · 27 个叶子分类 · 定义与判定边界">
      <template #actions>
        <el-input
          v-model="keyword"
          class="search-input"
          placeholder="搜索分类名称 / 代码 / 关键词"
          clearable
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button type="primary" @click="openCreate">
          <el-icon><Plus /></el-icon>
          新增分类
        </el-button>
      </template>
    </AdminPageHeader>

    <section class="taxonomy-intro">
      <div>
        <h2>玩家分类不可靠，AI 按定义纠正</h2>
        <p>这里定义了每个分类的判定边界。玩家提单时选的分类只是线索，系统结合这些定义与历史工单给出建议，由管理员最终确认。</p>
      </div>
      <div class="intro-stats">
        <div><strong>{{ activeGroups.length }}</strong><span>领域</span></div>
        <div><strong>{{ activeCount }}</strong><span>启用分类</span></div>
        <div><strong>{{ categories.length }}</strong><span>分类总数</span></div>
      </div>
    </section>

    <div v-loading="catalog.loading" class="taxonomy-groups">
      <section v-for="group in visibleGroups" :key="group.domain" class="domain-section">
        <header class="domain-head">
          <span class="domain-dot" :style="{ background: group.meta.color }"></span>
          <h3>{{ group.meta.label }}</h3>
          <span class="domain-code">{{ group.domain }}</span>
          <span class="domain-count">{{ group.items.length }} 类</span>
        </header>

        <div class="category-cards">
          <article
            v-for="item in group.items"
            :key="item.id"
            class="category-card"
            :class="{ inactive: item.active !== 1 }"
          >
            <div class="category-card-head">
              <span class="category-dot" :style="{ background: group.meta.color }"></span>
              <strong>{{ item.name }}</strong>
              <span class="category-code">{{ item.code }}</span>
              <el-tag v-if="item.active !== 1" size="small" type="info">已停用</el-tag>
              <div class="card-actions">
                <el-button text size="small" @click="openEdit(item)">
                  <el-icon><EditPen /></el-icon>
                </el-button>
                <el-button
                  v-if="item.active !== 1"
                  text
                  size="small"
                  type="primary"
                  @click="restoreCategory(item)"
                >
                  恢复
                </el-button>
                <el-button
                  v-else-if="item.code !== 'OTHER'"
                  text
                  size="small"
                  type="danger"
                  @click="removeCategory(item)"
                >
                  <el-icon><Delete /></el-icon>
                </el-button>
              </div>
            </div>
            <p class="category-def">{{ item.definition || '暂无定义' }}</p>
            <div v-if="item.keywords" class="keyword-list">
              <span v-for="kw in splitKeywords(item.keywords)" :key="kw">{{ kw }}</span>
            </div>
            <div class="example-grid">
              <div class="example positive">
                <span>正例</span>
                <p>{{ item.positiveExamples || '—' }}</p>
              </div>
              <div class="example negative">
                <span>易混反例</span>
                <p>{{ item.negativeExamples || '—' }}</p>
              </div>
            </div>
          </article>
        </div>
      </section>
      <el-empty v-if="!visibleGroups.length" description="没有匹配的分类" />
    </div>

    <el-dialog
      v-model="dialogVisible"
      width="min(700px, 94vw)"
      top="6vh"
      destroy-on-close
      :close-on-click-modal="false"
    >
      <div class="taxonomy-dialog">
        <header class="dialog-head">
          <div class="dialog-icon">{{ dialogMode === 'create' ? '＋' : '⌘' }}</div>
          <div>
            <span class="gbt-eyebrow">TAXONOMY EDITOR</span>
            <h2>{{ dialogMode === 'create' ? '新增分类' : '编辑分类' }}</h2>
          </div>
          <el-button text circle class="dialog-close" @click="dialogVisible = false">
            <el-icon><Close /></el-icon>
          </el-button>
        </header>

        <div class="dialog-body">
          <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-position="top">
            <div class="form-two">
              <el-form-item label="所属领域" prop="domain">
                <el-select v-model="editForm.domain" placeholder="选择领域" style="width: 100%">
                  <el-option
                    v-for="domain in DOMAIN_ORDER"
                    :key="domain"
                    :label="domainMeta(domain).label"
                    :value="domain"
                  >
                    <span class="domain-option-dot" :style="{ background: domainMeta(domain).color }"></span>
                    {{ domainMeta(domain).label }}
                  </el-option>
                </el-select>
              </el-form-item>
              <el-form-item label="分类编码" prop="code">
                <el-input
                  v-model="editForm.code"
                  :disabled="dialogMode === 'edit'"
                  placeholder="如 CLIENT_CRASH"
                  @input="editForm.code = editForm.code.toUpperCase()"
                />
                <div class="form-note">创建后不可修改，历史工单会引用它</div>
              </el-form-item>
            </div>
            <el-form-item label="分类名称" prop="name">
              <el-input v-model="editForm.name" placeholder="如 闪退/崩溃" />
            </el-form-item>
            <el-form-item label="判定定义" prop="definition">
              <el-input
                v-model="editForm.definition"
                type="textarea"
                :rows="4"
                placeholder="这个分类的判定边界是什么？将用于分诊判断"
              />
            </el-form-item>
            <el-form-item label="关键词（逗号分隔）">
              <el-input v-model="editForm.keywords" placeholder="闪退,崩溃,黑屏" />
            </el-form-item>
            <div class="form-two">
              <el-form-item label="正例">
                <el-input v-model="editForm.positiveExamples" type="textarea" :rows="3" placeholder="进副本加载到 90% 黑屏" />
              </el-form-item>
              <el-form-item label="易混反例">
                <el-input v-model="editForm.negativeExamples" type="textarea" :rows="3" placeholder="画面卡住但几秒后恢复（属卡顿）" />
              </el-form-item>
            </div>
            <el-form-item label="排序值">
              <el-input-number v-model="editForm.sortOrder" :min="0" :max="9999" controls-position="right" />
            </el-form-item>
          </el-form>
        </div>

        <footer class="dialog-foot">
          <span class="dialog-note">保存后，新分类将用于后续工单分诊；历史工单记录不受影响。</span>
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="saveCategory">保存分类</el-button>
        </footer>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Close, Delete, EditPen, Plus, Search } from '@element-plus/icons-vue'
import AdminPageHeader from '@/components/AdminPageHeader.vue'
import { useCatalogStore } from '@/stores/catalog'
import { createCategory, disableCategory, updateCategory } from '@/api/categories'
import { errorMessage } from '@/api/http'
import type { BugCategory } from '@/api/types'
import { DOMAIN_ORDER, domainMeta } from '@/constants/categories'

const catalog = useCatalogStore()
const keyword = ref('')
const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)
const editFormRef = ref<FormInstance>()

const editForm = reactive({
  domain: 'CLIENT',
  code: '',
  name: '',
  definition: '',
  keywords: '',
  positiveExamples: '',
  negativeExamples: '',
  sortOrder: 0
})

const editRules: FormRules = {
  domain: [{ required: true, message: '请选择领域', trigger: 'change' }],
  code: [{ required: true, message: '请填写分类编码', trigger: 'blur' }],
  name: [{ required: true, message: '请填写分类名称', trigger: 'blur' }],
  definition: [{ required: true, message: '请填写判定定义', trigger: 'blur' }]
}

const categories = computed(() => catalog.categories)

const activeCount = computed(() => categories.value.filter((item) => item.active === 1).length)

const activeGroups = computed(() =>
  DOMAIN_ORDER.map((domain) => ({
    domain,
    meta: domainMeta(domain),
    items: categories.value.filter((item) => item.domain === domain && item.active === 1)
  })).filter((group) => group.items.length)
)

const visibleGroups = computed(() => {
  const query = keyword.value.trim().toLowerCase()
  return DOMAIN_ORDER.map((domain) => ({
    domain,
    meta: domainMeta(domain),
    items: categories.value.filter((item) => {
      if (item.domain !== domain) return false
      if (!query) return true
      return `${item.name} ${item.code} ${item.keywords} ${item.definition}`.toLowerCase().includes(query)
    })
  })).filter((group) => group.items.length)
})

function splitKeywords(value: string): string[] {
  return value.split(/[,，、;；\s]+/).filter(Boolean).slice(0, 8)
}

function resetForm() {
  editForm.domain = 'CLIENT'
  editForm.code = ''
  editForm.name = ''
  editForm.definition = ''
  editForm.keywords = ''
  editForm.positiveExamples = ''
  editForm.negativeExamples = ''
  editForm.sortOrder = 0
}

function openCreate() {
  dialogMode.value = 'create'
  editingId.value = null
  resetForm()
  dialogVisible.value = true
}

function openEdit(item: BugCategory) {
  dialogMode.value = 'edit'
  editingId.value = item.id
  editForm.domain = item.domain
  editForm.code = item.code
  editForm.name = item.name
  editForm.definition = item.definition
  editForm.keywords = item.keywords
  editForm.positiveExamples = item.positiveExamples
  editForm.negativeExamples = item.negativeExamples
  editForm.sortOrder = item.sortOrder ?? 0
  dialogVisible.value = true
}

async function saveCategory() {
  const valid = await editFormRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const payload = {
      domain: editForm.domain,
      code: editForm.code.trim().toUpperCase(),
      name: editForm.name.trim(),
      definition: editForm.definition.trim(),
      keywords: editForm.keywords.trim(),
      positiveExamples: editForm.positiveExamples.trim(),
      negativeExamples: editForm.negativeExamples.trim(),
      sortOrder: editForm.sortOrder
    }
    if (dialogMode.value === 'create') {
      await createCategory(payload)
      ElMessage.success('分类已创建')
    } else if (editingId.value) {
      await updateCategory(editingId.value, payload)
      ElMessage.success('分类已更新')
    }
    dialogVisible.value = false
    await catalog.load(true)
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

async function removeCategory(item: BugCategory) {
  try {
    await ElMessageBox.confirm(
      `确定停用「${item.name}」吗？停用后不再用于新工单，历史工单记录会保留。`,
      '停用分类',
      { confirmButtonText: '停用', cancelButtonText: '取消', type: 'warning' }
    )
  } catch {
    return
  }
  try {
    await disableCategory(item.id)
    ElMessage.success('分类已停用')
    await catalog.load(true)
  } catch (error) {
    ElMessage.error(errorMessage(error))
  }
}

async function restoreCategory(item: BugCategory) {
  try {
    await createCategory({
      domain: item.domain,
      code: item.code,
      name: item.name,
      definition: item.definition,
      keywords: item.keywords,
      positiveExamples: item.positiveExamples,
      negativeExamples: item.negativeExamples,
      sortOrder: item.sortOrder
    })
    ElMessage.success('分类已恢复')
    await catalog.load(true)
  } catch (error) {
    ElMessage.error(errorMessage(error))
  }
}

onMounted(() => {
  catalog.load().catch((error) => ElMessage.error(errorMessage(error)))
})
</script>

<style scoped>
.taxonomy-intro {
  display: flex;
  align-items: center;
  gap: 26px;
  margin-bottom: 24px;
  padding: 23px 26px;
  border: 1px solid rgba(220, 228, 238, 0.9);
  border-radius: var(--gbt-radius-lg);
  background: linear-gradient(120deg, rgba(14, 124, 134, 0.06), rgba(255, 255, 255, 0.72));
}
.taxonomy-intro > div:first-child {
  flex: 1;
}
.taxonomy-intro h2 {
  margin: 0;
  font-family: var(--gbt-font-display);
  font-size: 20px;
  letter-spacing: -0.02em;
}
.taxonomy-intro p {
  max-width: 680px;
  margin: 7px 0 0;
  color: var(--gbt-muted);
  font-size: 11.5px;
  line-height: 1.7;
}
.intro-stats {
  display: flex;
  gap: 28px;
  flex: none;
}
.intro-stats div {
  text-align: center;
}
.intro-stats strong {
  display: block;
  color: var(--gbt-brand);
  font-family: var(--gbt-font-display);
  font-size: 24px;
}
.intro-stats span {
  display: block;
  margin-top: 3px;
  color: var(--gbt-faint);
  font-size: 9px;
}
.taxonomy-groups {
  display: grid;
  gap: 28px;
  padding-bottom: 26px;
}
.domain-section {
  min-width: 0;
}
.domain-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.domain-dot,
.category-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  flex: none;
  border-radius: 50%;
}
.domain-head h3 {
  margin: 0;
  font-family: var(--gbt-font-display);
  font-size: 15px;
  letter-spacing: 0.01em;
}
.domain-code,
.domain-count {
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
  letter-spacing: 0.06em;
}
.domain-count {
  margin-left: auto;
}
.category-cards {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 13px;
}
.category-card {
  min-width: 0;
  padding: 16px 17px 14px;
  border: 1px solid rgba(220, 228, 238, 0.92);
  border-radius: 13px;
  background: rgba(255, 255, 255, 0.88);
  box-shadow: 0 5px 16px rgba(22, 32, 43, 0.035);
  transition: border-color 0.18s ease, transform 0.18s ease, box-shadow 0.18s ease;
}
.category-card:hover {
  transform: translateY(-1px);
  border-color: rgba(14, 124, 134, 0.25);
  box-shadow: 0 10px 26px rgba(22, 32, 43, 0.07);
}
.category-card.inactive {
  opacity: 0.62;
  background: #f8fafc;
}
.category-card-head {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
}
.category-card-head strong {
  overflow: hidden;
  color: var(--gbt-text);
  font-size: 12.5px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.category-code {
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 8.5px;
}
.card-actions {
  display: flex;
  margin-left: auto;
  flex: none;
}
.category-def {
  min-height: 38px;
  margin: 11px 0 9px;
  color: var(--gbt-muted);
  font-size: 10.5px;
  line-height: 1.7;
}
.keyword-list {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.keyword-list span {
  padding: 3px 6px;
  border-radius: 5px;
  color: var(--gbt-muted);
  background: #f2f6fa;
  font-size: 8.5px;
}
.example-grid {
  display: grid;
  gap: 5px;
  margin-top: 10px;
}
.example {
  padding: 7px 8px;
  border-radius: 6px;
  font-size: 9px;
  line-height: 1.5;
}
.example span {
  display: block;
  margin-bottom: 2px;
  font-size: 8px;
  font-weight: 500;
}
.example p {
  margin: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.example.positive {
  color: #486d13;
  background: rgba(91, 140, 26, 0.06);
}
.example.negative {
  color: #9a5d0a;
  background: rgba(217, 119, 6, 0.06);
}
.taxonomy-dialog {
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
  font-family: var(--gbt-font-display);
  font-size: 15px;
}
.dialog-head h2 {
  margin: 3px 0 0;
  font-family: var(--gbt-font-display);
  font-size: 21px;
}
.dialog-close {
  margin-left: auto;
}
.dialog-body {
  max-height: 68vh;
  overflow-y: auto;
  padding: 22px 24px;
}
.form-two {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}
.dialog-body :deep(.el-form-item) {
  margin-bottom: 15px;
}
.form-note {
  margin-top: 4px;
  color: var(--gbt-faint);
  font-size: 9.5px;
}
.domain-option-dot {
  display: inline-block;
  width: 7px;
  height: 7px;
  margin-right: 7px;
  border-radius: 50%;
  vertical-align: 1px;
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
@media (max-width: 1100px) {
  .category-cards {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .taxonomy-intro {
    align-items: flex-start;
    flex-direction: column;
    gap: 15px;
  }
}
@media (max-width: 720px) {
  .category-cards {
    grid-template-columns: 1fr;
  }
  .intro-stats {
    gap: 24px;
  }
  .form-two {
    grid-template-columns: 1fr;
  }
}
</style>
