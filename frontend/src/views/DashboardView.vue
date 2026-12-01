<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import type { EChartsOption } from 'echarts'
import { analyticsApi, cashApi } from '../api'
import type {
  CashRecord,
  DashboardIncomeExpense,
  MilestoneDrilldown,
  SalesExecution,
} from '../api/types'
import EChart from '../components/EChart.vue'
import Modal from '../components/Modal.vue'
import MoneyText from '../components/MoneyText.vue'
import StatusTag from '../components/StatusTag.vue'
import { can } from '../stores/auth'
import { toast } from '../stores/toast'
import { fmtDate, fmtMoney } from '../lib/format'
import { CASH_STATUS, CASH_TYPES, CONTRACT_STATUS, label } from '../lib/labels'

const today = new Date()
const year = ref(today.getFullYear())
const month = ref<number | ''>(today.getMonth() + 1)
const data = ref<DashboardIncomeExpense | null>(null)
const salesRows = ref<SalesExecution[]>([])
const loading = ref(true)
const error = ref('')
const salesLoading = ref(false)

const years = computed(() => {
  const current = today.getFullYear()
  return Array.from({ length: 6 }, (_, index) => current - 4 + index)
})

const canSeeSales = computed(() => can('contract.view') && can('fund.view'))

const monthCards = computed(() => {
  if (!data.value || month.value === '') return null
  return {
    in: data.value.monthActualIn,
    out: data.value.monthActualOut,
    net: data.value.monthNetCash,
    plan: data.value.selectedMonthPlanIn,
  }
})

const nextPlan = computed(() => {
  if (!data.value || data.value.nextMonthPlanIn === null) return null
  return data.value.nextMonthPlanIn
})

const yearPlan = computed(() => {
  if (!data.value) return 0
  return data.value.months.reduce((sum, row) => sum + Number(row.planIn ?? 0), 0)
})

const chartOption = computed<EChartsOption>(() => {
  const rows = data.value?.months ?? []
  const labels = rows.map((row) => `${row.month.slice(5)}月`)
  const selectedIndex = month.value === '' ? -1 : Number(month.value) - 1
  const next = new Date(today.getFullYear(), today.getMonth() + 1, 1)
  const nextLabel = `${String(next.getMonth() + 1).padStart(2, '0')}月`
  const showNextMark = next.getFullYear() === year.value && labels.includes(nextLabel)

  return {
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      formatter: (params: any) => {
        const list = Array.isArray(params) ? params : [params]
        const index = list[0]?.dataIndex ?? 0
        const row = rows[index]
        if (!row) return ''
        const types = Object.keys(CASH_TYPES)
        const inLines = types
          .filter((type) => Number(row.actualInByType[type] ?? 0) !== 0)
          .map(
            (type) =>
              `<div style="color:#64757f">回款·${CASH_TYPES[type]}：${fmtMoney(row.actualInByType[type])}</div>`,
          )
          .join('')
        const outLines = types
          .filter((type) => Number(row.actualOutByType[type] ?? 0) !== 0)
          .map(
            (type) =>
              `<div style="color:#64757f">付款·${CASH_TYPES[type]}：${fmtMoney(row.actualOutByType[type])}</div>`,
          )
          .join('')
        return [
          `<div style="font-weight:650;margin-bottom:6px">${row.month}</div>`,
          `<div>实际回款：${fmtMoney(row.actualIn)}</div>`,
          `<div>实际付款：${fmtMoney(row.actualOut)}</div>`,
          `<div>计划回款：${fmtMoney(row.planIn)}</div>`,
          `<div style="margin-top:6px;border-top:1px solid #edf0f1;padding-top:6px">${inLines}${outLines}</div>`,
        ].join('')
      },
    },
    legend: {
      top: 0,
      data: ['实际回款', '实际付款', '计划回款'],
      textStyle: { color: '#33454f', fontSize: 12 },
    },
    grid: { left: 56, right: 24, top: 44, bottom: 34 },
    xAxis: {
      type: 'category',
      data: labels,
      axisLine: { lineStyle: { color: '#dde3e6' } },
      axisTick: { show: false },
      axisLabel: { color: '#64757f' },
    },
    yAxis: {
      type: 'value',
      axisLabel: {
        color: '#64757f',
        formatter: (value: number) =>
          Math.abs(value) >= 10000 ? `${(value / 10000).toFixed(1)}万` : String(value),
      },
      splitLine: { lineStyle: { color: '#edf0f1' } },
    },
    series: [
      {
        name: '实际回款',
        type: 'bar',
        stack: 'cash',
        barMaxWidth: 28,
        itemStyle: { color: '#0f766e', borderRadius: [4, 4, 0, 0] },
        data: rows.map((row, index) => ({
          value: Number(row.actualIn ?? 0),
          itemStyle:
            index === selectedIndex
              ? { borderColor: '#0d1f2d', borderWidth: 2, borderRadius: [4, 4, 0, 0] }
              : undefined,
        })),
      },
      {
        name: '实际付款',
        type: 'bar',
        stack: 'cash',
        barMaxWidth: 28,
        itemStyle: { color: '#b45309', borderRadius: [0, 0, 4, 4] },
        data: rows.map((row, index) => ({
          value: -Number(row.actualOut ?? 0),
          itemStyle:
            index === selectedIndex
              ? { borderColor: '#0d1f2d', borderWidth: 2, borderRadius: [0, 0, 4, 4] }
              : undefined,
        })),
      },
      {
        name: '计划回款',
        type: 'line',
        smooth: false,
        symbol: 'circle',
        symbolSize: 6,
        lineStyle: { color: '#1d4ed8', width: 2 },
        itemStyle: { color: '#1d4ed8' },
        data: rows.map((row, index) => ({
          value: Number(row.planIn ?? 0),
          symbolSize: index === selectedIndex ? 11 : 6,
        })),
        markPoint:
          showNextMark && nextPlan.value !== null
            ? {
                symbol: 'pin',
                symbolSize: 42,
                itemStyle: { color: '#1d4ed8' },
                label: { color: '#fff', fontSize: 10, formatter: '下月' },
                data: [{ name: '下月计划', coord: [nextLabel, Number(nextPlan.value)] }],
              }
            : undefined,
      },
    ],
  }
})

const drill = ref({
  open: false,
  title: '',
  kind: 'CASH' as 'CASH' | 'MILESTONE',
  direction: 'IN',
  loading: false,
  cash: [] as CashRecord[],
  milestones: [] as MilestoneDrilldown[],
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    data.value = await analyticsApi.incomeExpense(
      year.value,
      month.value === '' ? undefined : month.value,
    )
  } catch (e) {
    error.value = e instanceof Error ? e.message : '驾驶舱数据加载失败'
    data.value = null
  } finally {
    loading.value = false
  }
  if (canSeeSales.value) {
    salesLoading.value = true
    try {
      salesRows.value = await analyticsApi.salesExecution(year.value)
    } catch {
      salesRows.value = []
    } finally {
      salesLoading.value = false
    }
  }
}

function monthRange(value: string) {
  const [y, m] = value.split('-').map(Number)
  const last = new Date(y, m, 0).getDate()
  return {
    from: `${value}-01`,
    to: `${value}-${String(last).padStart(2, '0')}`,
  }
}

async function openCashDrill(index: number, direction: string) {
  if (!can('fund.view')) {
    toast('没有资金明细权限', 'error')
    return
  }
  const row = data.value?.months[index]
  if (!row) return
  const range = monthRange(row.month)
  drill.value = {
    open: true,
    title: `${row.month} ${direction === 'IN' ? '实际回款' : '实际付款'}明细`,
    kind: 'CASH',
    direction,
    loading: true,
    cash: [],
    milestones: [],
  }
  try {
    const page = await cashApi.list({
      from: range.from,
      to: range.to,
      direction,
      page: 1,
      size: 100,
    })
    drill.value.cash = page.items
  } catch (e) {
    toast(e instanceof Error ? e.message : '明细加载失败', 'error')
    drill.value.open = false
  } finally {
    drill.value.loading = false
  }
}

async function openMilestoneDrill(index: number) {
  if (!can('contract.view')) return
  const row = data.value?.months[index]
  if (!row) return
  drill.value = {
    open: true,
    title: `${row.month} 计划回款节点`,
    kind: 'MILESTONE',
    direction: 'IN',
    loading: true,
    cash: [],
    milestones: [],
  }
  try {
    drill.value.milestones = await analyticsApi.dashboardMilestones(row.month, row.month)
  } catch (e) {
    toast(e instanceof Error ? e.message : '节点加载失败', 'error')
    drill.value.open = false
  } finally {
    drill.value.loading = false
  }
}

function handleChartClick(params: any) {
  const index = Number(params?.dataIndex ?? 0)
  if (params?.seriesName === '计划回款') {
    void openMilestoneDrill(index)
  } else if (params?.seriesName === '实际回款') {
    void openCashDrill(index, 'IN')
  } else if (params?.seriesName === '实际付款') {
    void openCashDrill(index, 'OUT')
  }
}

function rateText(value: number | string | null) {
  if (value === null || value === undefined || value === '') return '—'
  return `${Number(value).toFixed(2)}%`
}

watch([year, month], load)
onMounted(load)
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h1>经营驾驶舱</h1>
        <p class="page-sub">
          资金口径 · 不含期初 · {{ data?.allScope ? '部门全量数据' : '当前账号数据范围' }}
        </p>
      </div>
      <div class="actions" style="display: flex; gap: 10px; align-items: center">
        <select v-model.number="year" class="select" style="width: 110px">
          <option v-for="item in years" :key="item" :value="item">{{ item }} 年</option>
        </select>
        <select v-model="month" class="select" style="width: 110px">
          <option value="">全年</option>
          <option v-for="m in 12" :key="m" :value="m">{{ m }} 月</option>
        </select>
        <RouterLink v-if="can('contract.view')" class="btn" to="/contracts">合同管理</RouterLink>
        <RouterLink v-if="can('contract.graph')" class="btn" to="/relations">关联图谱</RouterLink>
      </div>
    </div>

    <div v-if="loading" class="loading-line">加载中…</div>
    <section v-else-if="error" class="card">
      <div class="empty">
        <strong>驾驶舱数据加载失败</strong>
        {{ error }}
        <div style="margin-top: 10px">
          <button class="btn" type="button" @click="load">重试</button>
        </div>
      </div>
    </section>

    <template v-else-if="data">
      <div class="stat-grid">
        <template v-if="monthCards">
          <div class="stat stat-blue">
            <div class="stat-label">当月实际回款</div>
            <div class="stat-value"><MoneyText :value="monthCards.in" /></div>
            <div class="stat-foot">{{ year }} 年 {{ month }} 月</div>
          </div>
          <div class="stat stat-amber">
            <div class="stat-label">当月实际付款</div>
            <div class="stat-value"><MoneyText :value="monthCards.out" /></div>
            <div class="stat-foot">含资产购置与运营支出</div>
          </div>
          <div class="stat" :class="Number(monthCards.net) >= 0 ? 'stat-green' : 'stat-amber'">
            <div class="stat-label">当月净现金流</div>
            <div class="stat-value"><MoneyText :value="monthCards.net" /></div>
            <div class="stat-foot">回款 − 付款</div>
          </div>
          <div class="stat stat-violet">
            <div class="stat-label">当月计划回款</div>
            <div class="stat-value"><MoneyText :value="monthCards.plan" /></div>
            <div class="stat-foot">收款节点计划额，不扣回款</div>
          </div>
        </template>
        <template v-else>
          <div class="stat stat-blue">
            <div class="stat-label">本年累计回款</div>
            <div class="stat-value"><MoneyText :value="data.yearActualIn" /></div>
            <div class="stat-foot">{{ year }} 年</div>
          </div>
          <div class="stat stat-amber">
            <div class="stat-label">本年累计付款</div>
            <div class="stat-value"><MoneyText :value="data.yearActualOut" /></div>
            <div class="stat-foot">含资产购置与运营支出</div>
          </div>
          <div class="stat" :class="Number(data.yearNetCash) >= 0 ? 'stat-green' : 'stat-amber'">
            <div class="stat-label">本年净现金流</div>
            <div class="stat-value"><MoneyText :value="data.yearNetCash" /></div>
            <div class="stat-foot">回款 − 付款</div>
          </div>
          <div class="stat stat-violet">
            <div class="stat-label">{{ nextPlan !== null ? '下月计划回款' : '本年计划回款' }}</div>
            <div class="stat-value">
              <MoneyText :value="nextPlan !== null ? nextPlan : yearPlan" />
            </div>
            <div class="stat-foot">
              {{ nextPlan !== null ? '下一自然月到期收款节点' : '收款节点计划额，不扣回款' }}
            </div>
          </div>
        </template>
      </div>

      <div v-if="monthCards" class="inline-note" style="margin: 0 0 14px">
        本年累计：回款 <MoneyText :value="data.yearActualIn" />，付款
        <MoneyText :value="data.yearActualOut" />，净现金流
        <MoneyText :value="data.yearNetCash" />。
      </div>

      <section class="card">
        <div class="card-head">
          <div>
            <div class="card-title">月度回款与付款</div>
            <div class="card-hint">
              点击柱子查看当月明细；悬停查看按资金类型的构成。计划回款来自承揽合同的收款节点，不扣减已回款。
            </div>
          </div>
        </div>
        <div style="padding: 8px 12px 4px">
          <EChart :option="chartOption" height="380px" @chart-click="handleChartClick" />
        </div>
      </section>

      <section v-if="canSeeSales" class="card" style="margin-top: 16px">
        <div class="card-head">
          <div>
            <div class="card-title">承揽合同执行</div>
            <div class="card-hint">
              按 {{ year }} 年回款降序；外委付款按外委分配比例折算。点击合同进入执行情况。
            </div>
          </div>
          <RouterLink to="/contracts?type=SALES" style="font-size: 12px">全部承揽合同</RouterLink>
        </div>
        <div v-if="salesLoading" class="loading-line">加载中…</div>
        <div v-else-if="salesRows.length === 0" class="empty">
          <strong>暂无可统计的承揽合同</strong>
          新建承揽合同并录入收款节点与回款后，此处会显示执行情况
        </div>
        <div v-else class="table-wrap">
          <table class="data" style="min-width: 900px">
            <thead>
              <tr>
                <th>合同</th>
                <th>负责人</th>
                <th>状态</th>
                <th class="num">有效金额</th>
                <th class="num">累计回款</th>
                <th class="num">累计外委付款</th>
                <th class="num">本年回款</th>
                <th class="num">计划完成率</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in salesRows" :key="row.contractId">
                <td>
                  <RouterLink
                    :to="`/contracts/${row.contractId}?tab=execution`"
                    class="cell-main"
                  >
                    {{ row.contractName }}
                  </RouterLink>
                  <div class="cell-sub mono">{{ row.contractCode }}</div>
                </td>
                <td class="cell-sub">{{ row.ownerName || '—' }}</td>
                <td>
                  <StatusTag
                    :status="row.contractStatus"
                    :label="label(CONTRACT_STATUS, row.contractStatus)"
                  />
                </td>
                <td class="num"><MoneyText :value="row.currentAmount" /></td>
                <td class="num"><MoneyText :value="row.totalCollected" /></td>
                <td class="num"><MoneyText :value="row.totalOutsourcePaid" /></td>
                <td class="num"><MoneyText :value="row.yearCollected" /></td>
                <td class="num">{{ rateText(row.planCollectionRate) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <div class="inline-note" style="margin-top: 14px">
        口径说明：实际回款/付款取资金流水（有效、非期初、负数红冲参与净额）；计划回款取承揽合同收款节点；
        外委支出只计直接关联外委合同按外委分配比例折算的份额，不含自营人工、采购与项目公共成本。
      </div>
    </template>

    <Modal
      :open="drill.open"
      :title="drill.title"
      wide
      @close="drill.open = false"
    >
      <div v-if="drill.loading" class="loading-line">加载中…</div>
      <template v-else-if="drill.kind === 'CASH'">
        <div v-if="drill.cash.length === 0" class="empty">
          <strong>当月没有{{ drill.direction === 'IN' ? '回款' : '付款' }}记录</strong>
        </div>
        <div v-else class="table-wrap">
          <table class="data" style="min-width: 860px">
            <thead>
              <tr>
                <th>日期</th>
                <th>流水号</th>
                <th>方向</th>
                <th>类型</th>
                <th>合同</th>
                <th>项目</th>
                <th>往来单位</th>
                <th class="num">金额</th>
                <th>状态</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in drill.cash" :key="row.id">
                <td class="cell-sub">{{ fmtDate(row.transactionDate) }}</td>
                <td class="mono">{{ row.cashCode }}</td>
                <td>{{ row.direction === 'IN' ? '回款' : '付款' }}</td>
                <td>{{ label(CASH_TYPES, row.cashType) }}</td>
                <td>{{ row.contractName || '—' }}</td>
                <td>{{ row.projectName || '—' }}</td>
                <td>{{ row.counterpartyName || '—' }}</td>
                <td class="num"><MoneyText :value="row.amount" /></td>
                <td>
                  <StatusTag :status="row.status" :label="label(CASH_STATUS, row.status)" />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
      <template v-else>
        <div v-if="drill.milestones.length === 0" class="empty">
          <strong>当月没有计划回款节点</strong>
        </div>
        <div v-else class="table-wrap">
          <table class="data" style="min-width: 720px">
            <thead>
              <tr>
                <th>计划日期</th>
                <th>合同</th>
                <th>节点</th>
                <th class="num">计划金额</th>
                <th>完成</th>
                <th>合同状态</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in drill.milestones" :key="row.id">
                <td class="cell-sub">{{ fmtDate(row.plannedDate) }}</td>
                <td>
                  <div class="cell-main">{{ row.contractName }}</div>
                  <div class="cell-sub mono">{{ row.contractCode }}</div>
                </td>
                <td>{{ row.milestoneName }}</td>
                <td class="num"><MoneyText :value="row.plannedAmount" /></td>
                <td>{{ row.completed ? '已完成' : '未完成' }}</td>
                <td>{{ label(CONTRACT_STATUS, row.contractStatus) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </Modal>
  </div>
</template>
