<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import type { EChartsOption } from 'echarts'
import { analyticsApi } from '../api'
import type { ContractExecution } from '../api/types'
import EChart from './EChart.vue'
import MoneyText from './MoneyText.vue'
import StatusTag from './StatusTag.vue'
import { fmtDate } from '../lib/format'
import { CONTRACT_STATUS, label } from '../lib/labels'

const props = defineProps<{ contractId: number }>()

const execution = ref<ContractExecution | null>(null)
const loading = ref(true)
const error = ref('')

const months = computed(() => execution.value?.months ?? [])
const labels = computed(() => months.value.map((row) => row.month.slice(5)))
const longRange = computed(() => months.value.length > 12)

function yAxisFormatter(value: number) {
  return Math.abs(value) >= 10000 ? `${(value / 10000).toFixed(1)}万` : String(value)
}

function chartOption(
  planKey: 'planIncome' | 'planOutsourceExpense',
  actualKey: 'actualIncome' | 'actualOutsourceExpense',
  planName: string,
  actualName: string,
  planColor: string,
  actualColor: string,
): EChartsOption {
  return {
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: {
      top: 0,
      data: [planName, actualName],
      textStyle: { color: '#33454f', fontSize: 12 },
    },
    grid: { left: 56, right: 20, top: 42, bottom: longRange.value ? 52 : 30 },
    dataZoom: longRange.value
      ? [
          { type: 'inside' },
          { type: 'slider', height: 16, bottom: 6, borderColor: 'transparent' },
        ]
      : undefined,
    xAxis: {
      type: 'category',
      data: labels.value,
      axisLine: { lineStyle: { color: '#dde3e6' } },
      axisTick: { show: false },
      axisLabel: { color: '#64757f' },
    },
    yAxis: {
      type: 'value',
      axisLabel: { color: '#64757f', formatter: yAxisFormatter },
      splitLine: { lineStyle: { color: '#edf0f1' } },
    },
    series: [
      {
        name: planName,
        type: 'bar',
        barMaxWidth: 22,
        itemStyle: { color: planColor, borderRadius: [4, 4, 0, 0] },
        data: months.value.map((row) => Number(row[planKey] ?? 0)),
      },
      {
        name: actualName,
        type: 'bar',
        barMaxWidth: 22,
        itemStyle: { color: actualColor, borderRadius: [4, 4, 0, 0] },
        data: months.value.map((row) => Number(row[actualKey] ?? 0)),
      },
    ],
  }
}

const incomeOption = computed<EChartsOption>(() =>
  chartOption('planIncome', 'actualIncome', '计划回款', '实际回款', '#93c5fd', '#1d4ed8'),
)

const expenseOption = computed<EChartsOption>(() =>
  chartOption(
    'planOutsourceExpense',
    'actualOutsourceExpense',
    '计划外委支出',
    '实际外委付款',
    '#fcd34d',
    '#b45309',
  ),
)

const summary = computed(() => execution.value?.summary)

function diff(plan: number | string | undefined, actual: number | string | undefined) {
  return Number(plan ?? 0) - Number(actual ?? 0)
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    execution.value = await analyticsApi.execution(props.contractId)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '执行情况加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="tab-body">
    <div v-if="loading" class="loading-line">加载中…</div>
    <div v-else-if="error" class="empty">
      <strong>执行情况加载失败</strong>
      {{ error }}
      <div style="margin-top: 10px">
        <button class="btn" type="button" @click="load">重试</button>
      </div>
    </div>

    <template v-else-if="execution">
      <div style="display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap">
        <div>
          <div class="card-title">合同执行窗口</div>
          <div class="card-hint">
            {{ fmtDate(execution.windowStart) }} → {{ fmtDate(execution.windowEnd) }}
            · 资金口径 · 外委口径 · 不含期初
          </div>
        </div>
      </div>

      <div class="stat-grid" style="margin-top: 14px">
        <div class="stat stat-blue">
          <div class="stat-label">累计计划回款</div>
          <div class="stat-value"><MoneyText :value="summary?.planIncome" /></div>
          <div class="stat-foot">收款节点计划额</div>
        </div>
        <div class="stat stat-green">
          <div class="stat-label">累计实际回款</div>
          <div class="stat-value"><MoneyText :value="summary?.actualIncome" /></div>
          <div class="stat-foot">合同回款净额</div>
        </div>
        <div class="stat stat-violet">
          <div class="stat-label">计划回款差额</div>
          <div class="stat-value">
            <MoneyText :value="diff(summary?.planIncome, summary?.actualIncome)" />
          </div>
          <div class="stat-foot">计划 − 实际，不作逐笔核销</div>
        </div>
        <div class="stat stat-blue">
          <div class="stat-label">累计计划外委支出</div>
          <div class="stat-value"><MoneyText :value="summary?.planOutsourceExpense" /></div>
          <div class="stat-foot">按外委分配折算</div>
        </div>
        <div class="stat stat-amber">
          <div class="stat-label">累计实际外委付款</div>
          <div class="stat-value"><MoneyText :value="summary?.actualOutsourceExpense" /></div>
          <div class="stat-foot">按外委分配折算</div>
        </div>
        <div class="stat stat-violet">
          <div class="stat-label">外委付款差额</div>
          <div class="stat-value">
            <MoneyText
              :value="diff(summary?.planOutsourceExpense, summary?.actualOutsourceExpense)"
            />
          </div>
          <div class="stat-foot">计划 − 实际，不作逐笔核销</div>
        </div>
      </div>

      <div class="inline-note" style="margin-bottom: 14px">
        本视图只统计直接关联外委合同按外委分配比例折算的份额；不含自营人工、采购与项目公共成本，
        因此不展示合同利润。
      </div>

      <div v-if="execution.hiddenOutsourceCount > 0" class="inline-note warn" style="margin-bottom: 10px">
        有 {{ execution.hiddenOutsourceCount }} 份关联外委不在当前数据范围内，其计划与实际支出未计入。
      </div>
      <div v-if="execution.outsourcesWithoutPlan > 0" class="inline-note warn" style="margin-bottom: 10px">
        有 {{ execution.outsourcesWithoutPlan }} 份外委合同尚未维护付款节点，计划外委支出为空。
      </div>
      <div v-if="execution.hasOpeningCash" class="inline-note" style="margin-bottom: 10px">
        存在期初资金流水，执行视图不含期初。
      </div>

      <div v-if="months.length === 0" class="empty" style="padding: 30px">
        <strong>暂无可展示的执行数据</strong>
        在「履约节点」录入收款/付款计划、在「收付款」录入实际流水后，这里会显示月度对比
      </div>
      <div v-else style="display: grid; grid-template-columns: repeat(auto-fit, minmax(420px, 1fr)); gap: 16px">
        <section class="card">
          <div class="card-head">
            <div class="card-title">收入：计划回款 vs 实际回款</div>
          </div>
          <div style="padding: 6px 10px 2px">
            <EChart :option="incomeOption" height="320px" />
          </div>
        </section>
        <section class="card">
          <div class="card-head">
            <div class="card-title">外委支出：计划 vs 实际付款</div>
          </div>
          <div style="padding: 6px 10px 2px">
            <EChart :option="expenseOption" height="320px" />
          </div>
        </section>
      </div>

      <section class="card" style="margin-top: 16px">
        <div class="card-head">
          <div>
            <div class="card-title">关联外委合同</div>
            <div class="card-hint">支出按分配金额占外委合同有效金额的比例折算；不可见外委不显示金额。</div>
          </div>
        </div>
        <div v-if="execution.linkedOutsources.length === 0" class="empty">
          <strong>暂无可见的关联外委合同</strong>
          外委合同在自身详情中关联本承揽合同后，这里会显示折算份额
        </div>
        <div v-else class="table-wrap">
          <table class="data" style="min-width: 860px">
            <thead>
              <tr>
                <th>外委合同</th>
                <th>状态</th>
                <th class="num">有效金额</th>
                <th class="num">外委分配</th>
                <th class="num">折算比例</th>
                <th class="num">累计计划付款</th>
                <th class="num">累计实际付款</th>
                <th class="num">付款节点</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in execution.linkedOutsources" :key="row.contractId">
                <td>
                  <RouterLink :to="`/contracts/${row.contractId}?tab=milestones`" class="cell-main">
                    {{ row.contractName }}
                  </RouterLink>
                  <div class="cell-sub mono">{{ row.contractCode }}</div>
                </td>
                <td>
                  <StatusTag
                    :status="row.contractStatus"
                    :label="label(CONTRACT_STATUS, row.contractStatus)"
                  />
                </td>
                <td class="num"><MoneyText :value="row.currentAmount" /></td>
                <td class="num"><MoneyText :value="row.allocatedAmount" /></td>
                <td class="num">{{ (Number(row.share) * 100).toFixed(2) }}%</td>
                <td class="num"><MoneyText :value="row.planExpense" /></td>
                <td class="num"><MoneyText :value="row.actualExpense" /></td>
                <td class="num">
                  {{ row.paymentMilestoneCount }}
                  <span v-if="row.paymentMilestoneCount === 0" class="cell-sub">（未维护）</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
  </div>
</template>
