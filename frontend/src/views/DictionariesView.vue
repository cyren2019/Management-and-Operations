<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { dictionaryApi, numberRuleApi } from '../api'
import type { DictItem, NumberRule } from '../api/types'
import { toast } from '../stores/toast'

const items = ref<DictItem[]>([])
const rules = ref<NumberRule[]>([])
const loading = ref(true)
const error = ref('')

const TYPE_NAMES: Record<string, string> = {
  COST_CATEGORY: '成本分类',
  PROJECT_SOURCE: '项目来源',
  ASSET_CATEGORY: '资产类别',
  INVESTMENT_CATEGORY: '投资类别',
  DELIVERABLE_TYPE: '研发成果类型',
  RD_MATURITY: '研发成熟度',
  PAYMENT_METHOD: '收付款方式',
}

const BIZ_TYPE_NAMES: Record<string, string> = {
  PROJECT: '项目',
  CONTRACT: '合同',
  SETTLEMENT: '合同结算',
  COST: '成本',
  REVENUE: '收入确认',
  CASH: '资金流水',
  ASSET: '资产',
  RD_DELIVERABLE: '研发成果',
  ALLOCATION: '成本分摊',
  IMPORT: '导入批次',
  COUNTERPARTY: '往来单位',
}

const DATE_PATTERN_NAMES: Record<string, string> = {
  YYYY: '年',
  YYYYMM: '年月',
  YYYYMMDD: '年月日',
}

const groups = computed(() => {
  const map = new Map<string, DictItem[]>()
  for (const item of items.value) {
    const list = map.get(item.type) ?? []
    list.push(item)
    map.set(item.type, list)
  }
  return [...map.entries()]
    .map(([type, rows]) => ({
      type,
      name: TYPE_NAMES[type] ?? type,
      rows: rows.sort((a, b) => a.sortNo - b.sortNo),
    }))
    .sort((a, b) => a.name.localeCompare(b.name, 'zh-CN'))
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [dictItems, ruleItems] = await Promise.all([dictionaryApi.list(), numberRuleApi.list()])
    items.value = dictItems
    rules.value = ruleItems
  } catch (e) {
    error.value = e instanceof Error ? e.message : '字典加载失败'
    toast(error.value, 'error')
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h1>数据字典</h1>
        <p class="page-sub">下拉选项、分类口径与编号规则的统一定义。当前仅提供只读查询，维护入口随后续模块开放。</p>
      </div>
    </div>

    <div v-if="loading" class="loading-line">加载中…</div>
    <div v-else-if="error" class="card">
      <div class="empty">
        <strong>加载失败</strong>
        {{ error }}
        <div style="margin-top: 10px"><button class="btn" type="button" @click="load">重试</button></div>
      </div>
    </div>
    <div v-else class="dictionary-grid">
      <section v-for="group in groups" :key="group.type" class="card">
        <div class="card-head">
          <div class="card-title">{{ group.name }}</div>
          <div class="card-hint mono">{{ group.type }}</div>
        </div>
        <div class="table-wrap">
          <table class="data" style="min-width: 0">
            <thead>
              <tr>
                <th>编码</th>
                <th>名称</th>
                <th class="num">排序</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in group.rows" :key="row.code">
                <td class="mono">{{ row.code }}</td>
                <td>{{ row.name }}</td>
                <td class="num cell-sub">{{ row.sortNo }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>

    <section v-if="!loading && !error" class="card" style="margin-top: 14px">
      <div class="card-head">
        <div class="card-title">编号规则（只读）</div>
        <div class="card-hint">编码在新增时由服务端自动生成；规则修改只影响之后的新编号。</div>
      </div>
      <div class="table-wrap">
        <table class="data" style="min-width: 560px">
          <thead>
            <tr>
              <th>业务类型</th>
              <th>前缀</th>
              <th>期间格式</th>
              <th class="num">流水位数</th>
              <th>状态</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="rule in rules" :key="rule.bizType">
              <td>
                <div class="cell-main">{{ BIZ_TYPE_NAMES[rule.bizType] ?? rule.bizType }}</div>
                <div class="cell-sub mono">{{ rule.bizType }}</div>
              </td>
              <td class="mono">{{ rule.prefix }}</td>
              <td>{{ DATE_PATTERN_NAMES[rule.datePattern] ?? rule.datePattern }}</td>
              <td class="num">{{ rule.seqWidth }}</td>
              <td>{{ rule.enabled ? '启用' : '停用' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>

<style scoped>
.dictionary-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(300px, 1fr));
  gap: 14px;
}
</style>
