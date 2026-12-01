<template>
  <div class="gbt-page">
    <AdminPageHeader title="已确认工单" subtitle="管理员已确认分类的工单 · 只读存档">
      <template #actions>
        <el-input
          v-model="keyword"
          class="search-input"
          placeholder="搜索工单号 / 分类 / 关键词"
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
      <StatCard label="累计确认" code="TOTAL" :value="total" suffix="条" accent="lime" />
      <StatCard label="建议采纳率" code="ADOPT" :value="stats?.adoptRate ?? 0" suffix="%" />
      <StatCard
        label="人工纠正率"
        code="CORRECT"
        :value="stats ? Math.max(0, 100 - Number(stats.adoptRate || 0)).toFixed(1) : '—'"
        suffix="%"
        accent="orange"
      />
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
          <el-radio-button value="adopted">采纳 AI</el-radio-button>
          <el-radio-button value="corrected">人工纠正</el-radio-button>
        </el-radio-group>
        <div class="toolbar-spacer"></div>
        <span class="toolbar-note">共 {{ total }} 条 · 按确认时间倒序</span>
      </div>

      <el-table
        v-loading="loading"
        :data="records"
        row-key="id"
        class="confirmed-table"
        @row-click="openTicket"
      >
        <el-table-column label="工单号" width="146">
          <template #default="{ row }">
            <span class="ticket-no">{{ row.ticketNo }}</span>
          </template>
        </el-table-column>
        <el-table-column label="问题" min-width="300">
          <template #default="{ row }">
            <div class="ticket-title">{{ row.title }}</div>
            <div class="ticket-sub">
              {{ row.playerName || `玩家 #${row.userId}` }} · {{ row.platform }} {{ row.appVersion }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="最终分类" width="190">
          <template #default="{ row }">
            <div class="final-cell">
              <span class="final-name">{{ catalog.categoryName(row.finalCategoryCode) }}</span>
              <el-tag
                size="small"
                effect="light"
                :type="row.finalCategoryCode === row.aiCategoryCode ? 'success' : 'warning'"
              >
                {{ row.finalCategoryCode === row.aiCategoryCode ? '采纳 AI' : '人工纠正' }}
              </el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="确认人" width="150">
          <template #default="{ row }">
            <span class="confirm-who">{{ row.confirmedByName || (row.confirmedBy ? `管理员 #${row.confirmedBy}` : '—') }}</span>
          </template>
        </el-table-column>
        <el-table-column label="确认时间" width="156">
          <template #default="{ row }">
            <span class="confirm-time">{{ formatTime(row.confirmedAt) }}</span>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无已确认工单" />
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
      mode="confirmed"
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

const adminStore = useAdminStore()
const catalog = useCatalogStore()
const stats = computed(() => adminStore.stats)

const loading = ref(false)
const records = ref<BugTicket[]>([])
const total = ref(0)
const page = ref(1)
const size = 10
const filterMode = ref<'all' | 'adopted' | 'corrected'>('all')
const keyword = ref('')
const detailVisible = ref(false)
const activeTicketId = ref<number | null>(null)

function formatTime(value?: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(0, 16)
}

async function loadTickets() {
  loading.value = true
  try {
    const result = await getTickets({
      status: 'CONFIRMED',
      adopted: filterMode.value === 'adopted' ? true : undefined,
      corrected: filterMode.value === 'corrected' ? true : undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size
    })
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

onMounted(async () => {
  await Promise.all([catalog.load(), adminStore.loadStats()])
  await loadTickets()
})
</script>

<style scoped>
.list-card {
  padding: 16px 20px 18px;
}
.confirmed-table {
  margin-top: 6px;
  cursor: pointer;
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
.final-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}
.final-name {
  color: var(--gbt-text);
  font-size: 11.5px;
}
.confirm-who,
.confirm-time {
  color: var(--gbt-muted);
  font-family: var(--gbt-font-mono);
  font-size: 10px;
}
</style>
