<template>
  <div class="gbt-page">
    <AdminPageHeader title="待审工单" subtitle="按优先级智能排序 · 实时更新">
      <template #actions>
        <el-input
          v-model="keyword"
          class="search-input"
          placeholder="搜索工单号 / 关键词"
          clearable
          @keyup.enter="doSearch"
          @clear="doSearch"
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button @click="refresh">
          <el-icon><Refresh /></el-icon>
          刷新
        </el-button>
      </template>
    </AdminPageHeader>

    <div class="gbt-stat-grid">
      <StatCard label="待审工单" code="QUEUE" :value="stats?.pendingCount ?? 0" suffix="条" />
      <StatCard label="今日提交" code="TODAY" :value="stats?.todayCount ?? 0" suffix="条" accent="lime" />
      <StatCard label="建议采纳率" code="ADOPT" :value="stats?.adoptRate ?? 0" suffix="%" accent="orange" />
      <StatCard
        label="平均确认耗时"
        code="MTTR"
        :value="stats?.avgConfirmSeconds ?? '—'"
        :suffix="stats?.avgConfirmSeconds ? 's' : ''"
        accent="violet"
      />
    </div>

    <section class="gbt-content-card list-card">
      <div class="gbt-toolbar">
        <el-radio-group v-model="filterMode" @change="onFilterChange">
          <el-radio-button value="all">全部</el-radio-button>
          <el-radio-button value="high">高优先级</el-radio-button>
          <el-radio-button value="mismatch">待纠正</el-radio-button>
        </el-radio-group>
        <div class="toolbar-spacer"></div>
        <span class="toolbar-note">共 {{ total }} 条 · 按优先级排序</span>
      </div>

      <el-table
        v-loading="loading"
        :data="records"
        row-key="id"
        class="ticket-table"
        @row-click="openTicket"
      >
        <el-table-column label="工单号" width="146">
          <template #default="{ row }">
            <span class="ticket-no">{{ row.ticketNo }}</span>
          </template>
        </el-table-column>
        <el-table-column label="问题" min-width="270">
          <template #default="{ row }">
            <div class="ticket-title">{{ row.title }}</div>
            <div class="ticket-sub">
              {{ row.playerName || `玩家 #${row.userId}` }} · {{ row.platform }} {{ row.appVersion }}
              · {{ formatTime(row.createTime, 'time') }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="玩家自报 → AI 建议" min-width="260">
          <template #default="{ row }">
            <div class="category-pair">
              <span class="cat-chip" :class="row.playerCategoryCode === row.aiCategoryCode ? 'same' : 'diff'">
                {{ catalog.categoryName(row.playerCategoryCode) }}
              </span>
              <span class="pair-arrow">→</span>
              <span class="cat-chip ai">{{ row.aiCategoryCode ? catalog.categoryName(row.aiCategoryCode) : '待 AI 判定' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="置信度" width="124">
          <template #default="{ row }">
            <div class="confidence-cell">
              <div class="confidence-bar"><i :style="{ width: `${confidencePercent(row.aiConfidence)}%` }"></i></div>
              <span>{{ row.aiConfidence != null ? `${confidencePercent(row.aiConfidence)}%` : '—' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="优先级" width="92">
          <template #default="{ row }">
            <el-tag :type="priorityTagType(row.reviewPriority)" effect="light" size="small">
              {{ priorityLabel(row.reviewPriority) }}
            </el-tag>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无待审工单" />
        </template>
      </el-table>

      <el-pagination
        v-model:current-page="page"
        :page-size="size"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="loadTickets"
      />
    </section>

    <TicketDetailDialog
      v-model="detailVisible"
      :ticket-id="activeTicketId"
      mode="pending"
      @confirmed="onConfirmed"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import AdminPageHeader from '@/components/AdminPageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import TicketDetailDialog from '@/components/TicketDetailDialog.vue'
import { getTickets } from '@/api/tickets'
import { errorMessage } from '@/api/http'
import { useAdminStore } from '@/stores/admin'
import { useCatalogStore } from '@/stores/catalog'
import type { BugTicket } from '@/api/types'
import { priorityLabel, priorityTagType } from '@/constants/categories'

const adminStore = useAdminStore()
const catalog = useCatalogStore()

const loading = ref(false)
const records = ref<BugTicket[]>([])
const total = ref(0)
const page = ref(1)
const size = 10
const filterMode = ref<'all' | 'high' | 'mismatch'>('all')
const keyword = ref('')
const stats = computed(() => adminStore.stats)

const detailVisible = ref(false)
const activeTicketId = ref<number | null>(null)

function confidencePercent(value?: number | null): number {
  if (value === null || value === undefined) return 0
  return Math.round(Number(value) * 100)
}

function formatTime(value?: string | null, mode: 'date' | 'time' = 'date'): string {
  if (!value) return '—'
  const normalized = value.replace('T', ' ')
  return mode === 'time' ? normalized.slice(11, 16) : normalized.slice(0, 16)
}

async function loadTickets() {
  loading.value = true
  try {
    const query = {
      status: 'PENDING_REVIEW',
      priority: filterMode.value === 'high' ? 'HIGH' : undefined,
      mismatch: filterMode.value === 'mismatch' ? true : undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size
    }
    const result = await getTickets(query)
    records.value = result.records || []
    total.value = Number(result.total || 0)
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    loading.value = false
  }
}

function onFilterChange() {
  page.value = 1
  loadTickets()
}

function doSearch() {
  page.value = 1
  loadTickets()
}

async function refresh() {
  await Promise.all([adminStore.loadStats(true), loadTickets(), catalog.load(true)])
  ElMessage.success('已刷新')
}

function openTicket(row: BugTicket) {
  activeTicketId.value = row.id
  detailVisible.value = true
}

async function onConfirmed() {
  await Promise.all([adminStore.loadStats(true), loadTickets()])
}

onMounted(async () => {
  await Promise.all([catalog.load(), adminStore.loadStats()])
  await loadTickets()
})
</script>

<style scoped>
.list-card {
  padding: 16px 20px 18px;
}
.ticket-table {
  margin-top: 6px;
  cursor: pointer;
}
.ticket-table :deep(.el-table__row) {
  transition: background 0.15s ease;
}
.ticket-no {
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 10px;
}
.ticket-title {
  overflow: hidden;
  color: var(--gbt-ink);
  font-size: 13px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ticket-sub {
  margin-top: 5px;
  color: var(--gbt-faint);
  font-size: 9.5px;
}
.category-pair {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
}
.cat-chip {
  display: inline-flex;
  align-items: center;
  max-width: 108px;
  padding: 4px 8px;
  overflow: hidden;
  border: 1px solid var(--gbt-line);
  border-radius: 999px;
  color: var(--gbt-muted);
  background: #fff;
  font-size: 10px;
  line-height: 1;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cat-chip.same {
  border-color: rgba(91, 140, 26, 0.22);
  color: var(--gbt-lime);
  background: rgba(91, 140, 26, 0.05);
}
.cat-chip.diff {
  border-color: rgba(217, 119, 6, 0.24);
  color: var(--gbt-orange);
  background: rgba(217, 119, 6, 0.05);
}
.cat-chip.ai {
  border-color: rgba(14, 124, 134, 0.2);
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.05);
}
.pair-arrow {
  color: var(--gbt-faint);
  font-size: 11px;
}
.confidence-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}
.confidence-bar {
  width: 58px;
  height: 4px;
  overflow: hidden;
  border-radius: 4px;
  background: rgba(14, 124, 134, 0.1);
}
.confidence-bar i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, #0e7c86, #4db3bd);
}
.confidence-cell span {
  color: var(--gbt-muted);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
}
</style>
