<template>
  <el-dialog
    v-model="visible"
    width="min(1080px, 94vw)"
    top="4vh"
    destroy-on-close
    :close-on-click-modal="false"
    class="ticket-detail-dialog"
  >
    <div v-loading="loading" class="detail-shell">
      <template v-if="detail">
        <header class="detail-head">
          <div class="detail-icon" :class="{ confirmed: mode === 'confirmed' }">
            {{ mode === 'confirmed' ? '✓' : 'AI' }}
          </div>
          <div class="detail-title">
            <span class="tno">
              {{ detail.ticket.ticketNo }} · {{ ticketStatusText(detail.ticket.status) }}
            </span>
            <h2>{{ detail.ticket.title }}</h2>
          </div>
          <el-button v-if="mode === 'pending'" class="assistant-link" @click="openAssistant">
            <el-icon><ChatDotRound /></el-icon>
            AI 复审助手
          </el-button>
          <el-button text circle class="close-btn" @click="visible = false">
            <el-icon><Close /></el-icon>
          </el-button>
        </header>

        <div class="detail-body">
          <section class="detail-col left">
            <div class="gbt-section-title">玩家提交的反馈</div>
            <div class="player-quote">{{ detail.ticket.content }}</div>

            <div class="meta-grid">
              <div class="meta-item">
                <span>玩家</span>
                <strong>{{ detail.ticket.playerName || `玩家 #${detail.ticket.userId}` }}</strong>
              </div>
              <div class="meta-item">
                <span>平台 / 版本</span>
                <strong>{{ detail.ticket.platform }} · {{ detail.ticket.appVersion }}</strong>
              </div>
              <div class="meta-item">
                <span>玩家自报分类</span>
                <strong>{{ catalog.categoryName(detail.ticket.playerCategoryCode) }}</strong>
              </div>
              <div class="meta-item">
                <span>提交时间</span>
                <strong>{{ formatTime(detail.ticket.createTime) }}</strong>
              </div>
            </div>

            <div class="gbt-section-title attach-title">截图 / 视频</div>
            <AttachmentGallery :attachments="detail.attachments" />
          </section>

          <section class="detail-col right">
            <template v-if="mode === 'confirmed'">
              <div class="gbt-section-title">确认结果</div>
              <div class="confirm-banner">
                <span class="confirm-check">✓</span>
                <div>
                  <strong>{{ catalog.categoryName(detail.ticket.finalCategoryCode) }}</strong>
                  <p>
                    {{ detail.ticket.finalCategoryCode === detail.ticket.aiCategoryCode ? '采纳 AI 建议' : '人工纠正分类' }}
                  </p>
                </div>
              </div>
              <div class="meta-grid">
                <div class="meta-item">
                  <span>确认人</span>
                  <strong>{{ detail.ticket.confirmedByName || (detail.ticket.confirmedBy ? `管理员 #${detail.ticket.confirmedBy}` : '—') }}</strong>
                </div>
                <div class="meta-item">
                  <span>确认时间</span>
                  <strong>{{ formatTime(detail.ticket.confirmedAt) }}</strong>
                </div>
                <div class="meta-item">
                  <span>AI 建议</span>
                  <strong>{{ catalog.categoryName(detail.ticket.aiCategoryCode) }}</strong>
                </div>
                <div class="meta-item">
                  <span>AI 置信度</span>
                  <strong>{{ percent(detail.ticket.aiConfidence) }}</strong>
                </div>
              </div>
              <div v-if="detail.ticket.adminNote" class="admin-note">
                {{ detail.ticket.adminNote }}
              </div>
              <div class="gbt-section-title attach-title">AI 当时的建议</div>
            </template>

            <template v-else>
              <div class="gbt-section-title">AI 分诊建议</div>
            </template>

            <template v-if="detail.ticket.aiCategoryCode">
              <div class="ai-card">
                <div class="ai-main">
                  <div class="ai-mark">AI</div>
                  <div class="ai-copy">
                    <div class="ai-code">{{ detail.ticket.aiCategoryCode }}</div>
                    <h3>{{ detail.ticket.aiCategoryName || catalog.categoryName(detail.ticket.aiCategoryCode) }}</h3>
                  </div>
                  <div class="ai-confidence">{{ percent(detail.ticket.aiConfidence) }}</div>
                </div>
                <p class="ai-reason">{{ detail.ticket.aiReason || '暂无判定解释' }}</p>

                <div v-if="detail.candidates.length" class="candidate-list">
                  <div v-for="item in detail.candidates" :key="item.code" class="candidate-item">
                    <span class="code">{{ item.code }}</span>
                    <span class="candidate-name">{{ catalog.categoryName(item.code) }}</span>
                    <div class="candidate-bar">
                      <i :style="{ width: `${percentNumber(item.score)}%` }"></i>
                    </div>
                    <span class="candidate-score">{{ percent(item.score) }}</span>
                  </div>
                </div>
              </div>
            </template>
            <el-alert
              v-else
              title="该工单 AI 分诊降级，请人工判断分类"
              type="warning"
              :closable="false"
              show-icon
            />

            <div class="gbt-section-title attach-title">相似案例证据</div>
            <div v-if="detail.evidence.length" class="evidence-list">
              <div v-for="item in detail.evidence" :key="item.caseId" class="evidence-item">
                <div class="evidence-head">
                  <span>{{ item.caseId }}</span>
                  <strong>{{ percent(item.similarity) }}</strong>
                </div>
                <p>{{ item.snippet || '暂无摘要' }}</p>
              </div>
            </div>
            <el-empty v-else description="暂无相似案例证据" :image-size="52" />
          </section>
        </div>

        <footer class="detail-foot">
          <template v-if="mode === 'pending'">
            <div class="foot-select">
              <span class="foot-label">最终分类</span>
              <el-select
                v-model="selectedCode"
                filterable
                placeholder="选择最终分类"
                style="width: 264px"
              >
                <el-option-group
                  v-for="group in catalogGroups"
                  :key="group.domain"
                  :label="group.label"
                >
                  <el-option
                    v-for="item in group.items"
                    :key="item.code"
                    :label="item.name"
                    :value="item.code"
                  >
                    <span class="option-dot" :style="{ background: group.color }"></span>
                    <span>{{ item.name }}</span>
                    <span class="option-code">{{ item.code }}</span>
                  </el-option>
                </el-option-group>
              </el-select>
            </div>
            <el-input v-model="note" placeholder="补充说明（可选，会作为案例备注）" class="note-input" />
            <div class="foot-actions">
              <el-button
                :disabled="!canAdopt"
                :type="isAi ? 'primary' : 'default'"
                :loading="confirming && isAi"
                @click="submit"
              >
                采纳 AI 建议
              </el-button>
              <el-button
                :disabled="!canCorrect"
                :type="!isAi ? 'primary' : 'default'"
                :loading="confirming && !isAi"
                @click="submit"
              >
                纠正分类
              </el-button>
            </div>
          </template>
          <template v-else>
            <span class="foot-note">{{ detail.ticket.adminNote || '该工单已确认，只读存档。' }}</span>
            <el-button @click="visible = false">关闭</el-button>
          </template>
        </footer>
      </template>
      <el-skeleton v-else :rows="8" animated />
    </div>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, watch, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ChatDotRound, Close } from '@element-plus/icons-vue'
import AttachmentGallery from './AttachmentGallery.vue'
import { getTicketDetail, confirmTicket } from '@/api/tickets'
import { errorMessage } from '@/api/http'
import { useCatalogStore } from '@/stores/catalog'
import type { BugTicket, TicketDetail } from '@/api/types'
import { DOMAIN_ORDER, domainMeta, ticketStatusText } from '@/constants/categories'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    ticketId?: number | null
    mode?: 'pending' | 'confirmed'
  }>(),
  { ticketId: null, mode: 'pending' }
)

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  confirmed: []
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const router = useRouter()
const catalog = useCatalogStore()
const loading = ref(false)
const detail = ref<TicketDetail | null>(null)
const selectedCode = ref('')
const note = ref('')
const confirming = ref(false)

const isAi = computed(() => !!detail.value?.ticket.aiCategoryCode && selectedCode.value === detail.value.ticket.aiCategoryCode)
const canAdopt = computed(() => !!detail.value?.ticket.aiCategoryCode && selectedCode.value === detail.value.ticket.aiCategoryCode)
const canCorrect = computed(() => !!selectedCode.value && selectedCode.value !== detail.value?.ticket.aiCategoryCode)

const catalogGroups = computed(() => {
  return DOMAIN_ORDER.map((domain) => ({
    domain,
    label: domainMeta(domain).label,
    color: domainMeta(domain).color,
    items: catalog.activeCategories.filter((item) => item.domain === domain)
  })).filter((group) => group.items.length)
})

function percent(value?: number | null): string {
  if (value === null || value === undefined) return '—'
  return `${percentNumber(value)}%`
}

function percentNumber(value?: number | null): number {
  if (value === null || value === undefined) return 0
  return Math.round(Number(value) * 100)
}

function formatTime(value?: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 16)
}

function closeDialog() {
  visible.value = false
}

async function loadDetail() {
  if (!props.ticketId) return
  loading.value = true
  detail.value = null
  try {
    await catalog.load()
    detail.value = await getTicketDetail(props.ticketId)
    selectedCode.value = detail.value.ticket.aiCategoryCode || detail.value.ticket.playerCategoryCode || ''
    note.value = ''
  } catch (error) {
    ElMessage.error(errorMessage(error))
    visible.value = false
  } finally {
    loading.value = false
  }
}

watch(
  () => [props.modelValue, props.ticketId] as const,
  ([open]) => {
    if (open) loadDetail()
  }
)

function openAssistant() {
  if (!detail.value) return
  const ticketId = detail.value.ticket.id
  visible.value = false
  router.push({ name: 'admin-assistant', query: { ticketId: String(ticketId) } })
}

async function submit() {
  if (!detail.value || !selectedCode.value || confirming.value) return
  confirming.value = true
  try {
    await confirmTicket(detail.value.ticket.id, selectedCode.value, note.value.trim() || undefined)
    ElMessage.success(isAi.value ? '已采纳 AI 建议并确认' : '已纠正分类并确认')
    emit('confirmed')
    visible.value = false
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    confirming.value = false
  }
}
</script>

<style scoped>
.detail-shell {
  display: flex;
  flex-direction: column;
  height: min(88vh, 820px);
  background: #fff;
}
.detail-head {
  flex: none;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 18px 24px;
  border-bottom: 1px solid var(--gbt-line-soft);
  background: linear-gradient(180deg, #fbfdfe, #fff);
}
.detail-icon {
  width: 40px;
  height: 40px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 11px;
  color: #fff;
  background: linear-gradient(135deg, #0e7c86, #19a0a8);
  box-shadow: 0 6px 18px rgba(14, 124, 134, 0.22);
  font-family: var(--gbt-font-display);
  font-size: 13px;
  font-weight: 600;
}
.detail-icon.confirmed {
  background: linear-gradient(135deg, #5b8c1a, #86b83f);
  box-shadow: 0 6px 18px rgba(91, 140, 26, 0.18);
}
.detail-title {
  min-width: 0;
  flex: 1;
}
.detail-title .tno {
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 10px;
  letter-spacing: 0.04em;
}
.detail-title h2 {
  margin: 3px 0 0;
  overflow: hidden;
  font-family: var(--gbt-font-display);
  font-size: 21px;
  line-height: 1.25;
  letter-spacing: -0.01em;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.assistant-link {
  flex: none;
  border-color: rgba(14, 124, 134, 0.18);
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.04);
}
.close-btn {
  flex: none;
}
.detail-body {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
}
.detail-col {
  min-height: 0;
  overflow-y: auto;
  padding: 22px 24px;
}
.detail-col.left {
  border-right: 1px solid var(--gbt-line-soft);
  background: #fcfdff;
}
.detail-col.right {
  background: #fff;
}
.player-quote {
  margin-top: 14px;
  padding: 16px 18px;
  border: 1px solid #dce4ee;
  border-left: 3px solid rgba(14, 124, 134, 0.45);
  border-radius: 10px;
  color: #33465a;
  font-size: 13px;
  line-height: 1.9;
  white-space: pre-wrap;
}
.meta-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  margin-top: 14px;
}
.meta-item {
  padding: 10px 12px;
  border: 1px solid var(--gbt-line-soft);
  border-radius: 9px;
  background: #f7fafc;
}
.meta-item span {
  display: block;
  color: var(--gbt-faint);
  font-size: 9px;
  letter-spacing: 0.05em;
}
.meta-item strong {
  display: block;
  margin-top: 3px;
  overflow: hidden;
  color: var(--gbt-text);
  font-size: 12px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.attach-title {
  margin-top: 22px;
  margin-bottom: 11px;
}
.ai-card {
  margin-top: 14px;
  padding: 16px 17px;
  border: 1px solid rgba(14, 124, 134, 0.18);
  border-radius: 12px;
  background: linear-gradient(135deg, rgba(14, 124, 134, 0.06), rgba(14, 124, 134, 0.01));
}
.ai-main {
  display: flex;
  align-items: center;
  gap: 11px;
}
.ai-mark {
  width: 34px;
  height: 34px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 9px;
  color: #fff;
  background: linear-gradient(135deg, #0e7c86, #19a0a8);
  font-family: var(--gbt-font-mono);
  font-size: 10px;
  font-weight: 600;
}
.ai-copy {
  flex: 1;
  min-width: 0;
}
.ai-code {
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
  letter-spacing: 0.04em;
}
.ai-copy h3 {
  margin: 3px 0 0;
  font-family: var(--gbt-font-display);
  font-size: 19px;
  line-height: 1.2;
}
.ai-confidence {
  color: var(--gbt-brand);
  font-family: var(--gbt-font-display);
  font-size: 24px;
  letter-spacing: -0.03em;
}
.ai-reason {
  margin: 13px 0 0;
  color: var(--gbt-muted);
  font-size: 11.5px;
  line-height: 1.8;
}
.candidate-list {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed rgba(14, 124, 134, 0.16);
  display: grid;
  gap: 7px;
}
.candidate-item {
  display: grid;
  grid-template-columns: 112px minmax(0, 1fr) 90px 38px;
  align-items: center;
  gap: 8px;
  font-size: 10px;
}
.candidate-item .code {
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
}
.candidate-name {
  overflow: hidden;
  color: var(--gbt-text);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.candidate-bar {
  height: 4px;
  overflow: hidden;
  border-radius: 4px;
  background: rgba(14, 124, 134, 0.1);
}
.candidate-bar i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, #0e7c86, #4db3bd);
}
.candidate-score {
  color: var(--gbt-muted);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
  text-align: right;
}
.evidence-list {
  display: grid;
  gap: 9px;
}
.evidence-item {
  padding: 12px 13px;
  border: 1px solid var(--gbt-line-soft);
  border-radius: 9px;
  background: #fbfcfd;
}
.evidence-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 5px;
}
.evidence-head span {
  color: var(--gbt-brand);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
}
.evidence-head strong {
  color: var(--gbt-lime);
  font-family: var(--gbt-font-mono);
  font-size: 10px;
  font-weight: 500;
}
.evidence-item p {
  margin: 0;
  color: var(--gbt-muted);
  font-size: 10.5px;
  line-height: 1.7;
}
.confirm-banner {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 14px;
  padding: 16px 17px;
  border: 1px solid rgba(91, 140, 26, 0.22);
  border-radius: 11px;
  background: rgba(91, 140, 26, 0.06);
}
.confirm-check {
  width: 34px;
  height: 34px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 50%;
  color: #fff;
  background: linear-gradient(135deg, #5b8c1a, #86b83f);
  font-size: 15px;
}
.confirm-banner strong {
  font-family: var(--gbt-font-display);
  font-size: 18px;
}
.confirm-banner p {
  margin: 3px 0 0;
  color: var(--gbt-muted);
  font-size: 10px;
}
.admin-note {
  margin-top: 14px;
  padding: 11px 13px;
  border-radius: 9px;
  background: #f5f8fb;
  color: var(--gbt-muted);
  font-size: 11px;
  line-height: 1.7;
}
.detail-foot {
  flex: none;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 15px 24px;
  border-top: 1px solid var(--gbt-line-soft);
  background: linear-gradient(180deg, #fff, #fbfdfe);
}
.foot-select {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
}
.foot-label {
  color: var(--gbt-faint);
  font-size: 10px;
  white-space: nowrap;
}
.note-input {
  flex: 1;
  min-width: 120px;
}
.foot-actions {
  display: flex;
  gap: 8px;
  flex: none;
}
.foot-note {
  flex: 1;
  color: var(--gbt-muted);
  font-size: 11px;
}
.option-dot {
  display: inline-block;
  width: 6px;
  height: 6px;
  margin-right: 7px;
  border-radius: 50%;
  vertical-align: 1px;
}
.option-code {
  float: right;
  margin-left: 20px;
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
}
@media (max-width: 900px) {
  .detail-body {
    grid-template-columns: 1fr;
  }
  .detail-col.left {
    border-right: 0;
    border-bottom: 1px solid var(--gbt-line-soft);
  }
  .detail-foot {
    flex-wrap: wrap;
  }
  .foot-select,
  .note-input {
    flex-basis: 100%;
  }
  .foot-actions {
    margin-left: auto;
  }
}
</style>
