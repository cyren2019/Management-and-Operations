<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Graph } from '@antv/g6'
import type { EdgeData, GraphData, NodeData } from '@antv/g6'
import { relationApi, userApi } from '../api'
import type { GraphEdge, GraphNode, GraphView, UserLookup } from '../api/types'
import MoneyText from '../components/MoneyText.vue'
import {
  CONTRACT_DIRECTIONS,
  CONTRACT_RELATION_TYPES,
  CONTRACT_STATUS,
  CONTRACT_TYPES,
  PROJECT_STATUS,
  PROJECT_TYPES,
  label,
} from '../lib/labels'
import { fmtMoney } from '../lib/format'
import { toast } from '../stores/toast'

const route = useRoute()
const router = useRouter()

const canvasEl = ref<HTMLDivElement | null>(null)
let graph: Graph | null = null

const view = ref<GraphView | null>(null)
const loading = ref(false)
const error = ref('')
const users = ref<UserLookup[]>([])
const selectedNode = ref<GraphNode | null>(null)
const selectedEdge = ref<GraphEdge | null>(null)

function text(value: unknown): string {
  return typeof value === 'string' ? value : ''
}

function num(value: unknown): number | null {
  const n = Number(value)
  return Number.isFinite(n) && n > 0 ? n : null
}

const filters = reactive({
  keyword: text(route.query.keyword),
  projectType: text(route.query.projectType),
  projectStatus: text(route.query.projectStatus),
  contractType: text(route.query.contractType),
  contractDirection: text(route.query.contractDirection),
  relationType: text(route.query.relationType),
  managerId: num(route.query.managerId),
  ownerId: num(route.query.ownerId),
  includeIsolated: route.query.includeIsolated === 'true',
})

const focusProjectId = ref<number | null>(num(route.query.projectId))
const focusContractId = ref<number | null>(num(route.query.contractId))
const focusText = computed(() => {
  if (focusProjectId.value) {
    const node = view.value?.nodes.find(
      (item) => item.kind === 'PROJECT' && item.bizId === focusProjectId.value,
    )
    return node ? `项目 ${node.code} ${node.name}` : `项目 #${focusProjectId.value}`
  }
  if (focusContractId.value) {
    const node = view.value?.nodes.find(
      (item) => item.kind === 'CONTRACT' && item.bizId === focusContractId.value,
    )
    return node ? `合同 ${node.code} ${node.name}` : `合同 #${focusContractId.value}`
  }
  return ''
})

const nodeMap = computed(() => {
  const map = new Map<string, GraphNode>()
  for (const node of view.value?.nodes ?? []) {
    map.set(node.id, node)
  }
  return map
})

const selectedEdgeNodes = computed(() => {
  if (!selectedEdge.value) return null
  return {
    project: nodeMap.value.get(selectedEdge.value.source) ?? null,
    contract: nodeMap.value.get(selectedEdge.value.target) ?? null,
  }
})

const hasFilters = computed(() =>
  Boolean(
    filters.keyword ||
      filters.projectType ||
      filters.projectStatus ||
      filters.contractType ||
      filters.contractDirection ||
      filters.relationType ||
      filters.managerId ||
      filters.ownerId ||
      focusProjectId.value ||
      focusContractId.value,
  ),
)

const PROJECT_COLORS: Record<string, string> = {
  SALES: '#1d4ed8',
  RD: '#6d28d9',
  CAPITAL: '#0f766e',
  INTERNAL: '#64757f',
}

const CONTRACT_COLORS: Record<string, string> = {
  SALES: '#1d4ed8',
  OUTSOURCE: '#a2590b',
  PURCHASE: '#15803d',
  OTHER: '#64757f',
}

const RELATION_COLORS: Record<string, string> = {
  REVENUE_SOURCE: '#1d4ed8',
  OUTSOURCE_COST: '#a2590b',
  PURCHASE_COST: '#15803d',
  OTHER: '#64757f',
}

function shortName(value: string, max: number): string {
  return value.length > max ? `${value.slice(0, max)}…` : value
}

function buildData(current: GraphView): GraphData {
  const width = canvasEl.value?.clientWidth || 900
  const height = canvasEl.value?.clientHeight || 560
  const projectTotal = current.nodes.filter((node) => node.kind === 'PROJECT').length
  const contractTotal = current.nodes.length - projectTotal
  const projectIndex = new Map<string, number>()
  const contractIndex = new Map<string, number>()
  let projectCount = 0
  let contractCount = 0

  const nodes: NodeData[] = current.nodes.map((node) => {
    const isProject = node.kind === 'PROJECT'
    const index = isProject ? projectCount++ : contractCount++
    if (isProject) projectIndex.set(node.id, index)
    else contractIndex.set(node.id, index)
    const total = isProject ? projectTotal : contractTotal
    const spacing = total > 1 ? (isProject ? 64 : 50) : 0
    const color = isProject
      ? PROJECT_COLORS[node.subType] ?? '#64757f'
      : CONTRACT_COLORS[node.subType] ?? '#64757f'
    const y = height / 2 + (index - (total - 1) / 2) * spacing
    return {
      id: node.id,
      type: isProject ? 'circle' : 'rect',
      data: node as unknown as Record<string, unknown>,
      style: isProject
        ? {
            x: width * 0.3,
            y,
            size: 38,
            fill: color,
            stroke: '#ffffff',
            lineWidth: 2,
            labelText: shortName(node.name, 12),
            labelPlacement: 'bottom',
            labelFill: '#33454f',
            labelFontSize: 10,
            labelBackground: true,
            labelBackgroundFill: 'rgba(255,255,255,0.9)',
          }
        : {
            x: width * 0.7,
            y,
            size: [156, 36],
            radius: 6,
            fill: '#ffffff',
            stroke: color,
            lineWidth: 2,
            labelText: shortName(node.name, 14),
            labelPlacement: 'center',
            labelFill: color,
            labelFontSize: 10,
            labelBackground: false,
          },
    }
  })

  const maxWeight = Math.max(
    1,
    ...current.edges.map((edge) => Math.max(0, Number(edge.weight) || 0)),
  )
  const edges: EdgeData[] = current.edges.map((edge) => {
    const weight = Math.max(0, Number(edge.weight) || 0)
    const ratio = Math.log10(1 + weight) / Math.log10(1 + maxWeight)
    const variant = ((projectIndex.get(edge.source) ?? 0) +
      (contractIndex.get(edge.target) ?? 0)) % 3
    const placement = [0.25, 0.5, 0.75][variant]
    return {
      id: edge.id,
      source: edge.source,
      target: edge.target,
      data: edge as unknown as Record<string, unknown>,
      style: {
        stroke: RELATION_COLORS[edge.relationType] ?? '#9aa7ae',
        lineWidth: 1 + 4 * ratio,
        endArrow: true,
        endArrowSize: 8,
        labelText: `${label(CONTRACT_RELATION_TYPES, edge.relationType)} · ${fmtMoney(edge.weight)}`,
        labelPlacement: placement,
        labelOffsetY: -5,
        labelFontSize: 9,
        labelFill: '#64757f',
        labelBackground: true,
        labelBackgroundFill: 'rgba(255,255,255,0.86)',
      },
    }
  })

  return { nodes, edges }
}

function destroyGraph() {
  if (graph) {
    graph.destroy()
    graph = null
  }
  if (canvasEl.value) {
    canvasEl.value.innerHTML = ''
  }
}

async function draw() {
  destroyGraph()
  if (!canvasEl.value || !view.value || view.value.nodes.length === 0) return
  await nextTick()
  const width = canvasEl.value.clientWidth || 900
  const height = canvasEl.value.clientHeight || 560
  graph = new Graph({
    container: canvasEl.value,
    width,
    height,
    animation: false,
    data: buildData(view.value),
    node: {
      style: {
        labelFontFamily: '"Noto Sans SC", "PingFang SC", "Microsoft YaHei", sans-serif',
      },
    },
    edge: {
      style: {
        lineAppendWidth: 8,
      },
    },
    behaviors: ['drag-canvas', 'zoom-canvas', 'drag-element'],
  })
  graph.on('node:click', (event: any) => {
    const node = nodeMap.value.get(String(event?.target?.id ?? ''))
    if (node) {
      selectedEdge.value = null
      selectedNode.value = node
    }
  })
  graph.on('edge:click', (event: any) => {
    const edge = view.value?.edges.find((item) => item.id === String(event?.target?.id ?? ''))
    if (edge) {
      selectedNode.value = null
      selectedEdge.value = edge
    }
  })
  await graph.render()
  // 双列布局已给出稳定坐标；只有内容超出视口时才缩放适配。
  await graph.fitView({ when: 'overflow' }).catch(() => undefined)
}

function clearSelection() {
  selectedNode.value = null
  selectedEdge.value = null
}

function buildQuery(): Record<string, string> {
  const query: Record<string, string> = {}
  if (filters.keyword.trim()) query.keyword = filters.keyword.trim()
  if (filters.projectType) query.projectType = filters.projectType
  if (filters.projectStatus) query.projectStatus = filters.projectStatus
  if (filters.contractType) query.contractType = filters.contractType
  if (filters.contractDirection) query.contractDirection = filters.contractDirection
  if (filters.relationType) query.relationType = filters.relationType
  if (filters.managerId) query.managerId = String(filters.managerId)
  if (filters.ownerId) query.ownerId = String(filters.ownerId)
  if (filters.includeIsolated) query.includeIsolated = 'true'
  if (focusProjectId.value) query.projectId = String(focusProjectId.value)
  if (focusContractId.value) query.contractId = String(focusContractId.value)
  return query
}

async function load() {
  loading.value = true
  error.value = ''
  clearSelection()
  try {
    view.value = await relationApi.graph({
      keyword: filters.keyword.trim() || undefined,
      projectType: filters.projectType || undefined,
      projectStatus: filters.projectStatus || undefined,
      contractType: filters.contractType || undefined,
      contractDirection: filters.contractDirection || undefined,
      relationType: filters.relationType || undefined,
      managerId: filters.managerId,
      ownerId: filters.ownerId,
      projectId: focusProjectId.value,
      contractId: focusContractId.value,
      includeIsolated: filters.includeIsolated,
    })
    await draw()
  } catch (e) {
    view.value = null
    destroyGraph()
    error.value = e instanceof Error ? e.message : '关联图谱加载失败'
    toast(error.value, 'error')
  } finally {
    loading.value = false
  }
}

function applyFilters() {
  void router.replace({ query: buildQuery() })
  void load()
}

function resetFilters() {
  filters.keyword = ''
  filters.projectType = ''
  filters.projectStatus = ''
  filters.contractType = ''
  filters.contractDirection = ''
  filters.relationType = ''
  filters.managerId = null
  filters.ownerId = null
  filters.includeIsolated = false
  focusProjectId.value = null
  focusContractId.value = null
  applyFilters()
}

function clearFocus() {
  if (focusProjectId.value) focusProjectId.value = null
  if (focusContractId.value) focusContractId.value = null
  applyFilters()
}

function openNode() {
  if (!selectedNode.value) return
  const node = selectedNode.value
  void router.push(
    node.kind === 'PROJECT' ? `/projects/${node.bizId}` : `/contracts/${node.bizId}`,
  )
}

onMounted(async () => {
  void userApi.lookup().then((rows) => (users.value = rows)).catch(() => undefined)
  await load()
})

onBeforeUnmount(destroyGraph)
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h1>关联图谱</h1>
        <p class="page-sub">
          项目与合同的多对多关联。节点按类型着色，边宽与标签按分配金额缩放；点击节点或边查看详情。
        </p>
      </div>
    </div>

    <section class="card">
      <form class="filters" @submit.prevent="applyFilters">
        <input
          v-model="filters.keyword"
          class="input grow"
          placeholder="项目/合同编码或名称"
        />
        <select v-model="filters.projectType" class="select">
          <option value="">全部项目类型</option>
          <option v-for="(name, code) in PROJECT_TYPES" :key="code" :value="code">{{ name }}</option>
        </select>
        <select v-model="filters.projectStatus" class="select">
          <option value="">全部项目状态</option>
          <option v-for="(name, code) in PROJECT_STATUS" :key="code" :value="code">{{ name }}</option>
        </select>
        <select v-model="filters.contractType" class="select">
          <option value="">全部合同类型</option>
          <option v-for="(name, code) in CONTRACT_TYPES" :key="code" :value="code">{{ name }}</option>
        </select>
        <select v-model="filters.contractDirection" class="select">
          <option value="">全部收付方向</option>
          <option v-for="(name, code) in CONTRACT_DIRECTIONS" :key="code" :value="code">{{ name }}</option>
        </select>
        <select v-model="filters.relationType" class="select">
          <option value="">全部关系类型</option>
          <option v-for="(name, code) in CONTRACT_RELATION_TYPES" :key="code" :value="code">
            {{ name }}
          </option>
        </select>
        <select v-model="filters.managerId" class="select">
          <option :value="null">全部项目负责人</option>
          <option v-for="user in users" :key="user.id" :value="user.id">
            {{ user.displayName }}
          </option>
        </select>
        <select v-model="filters.ownerId" class="select">
          <option :value="null">全部合同负责人</option>
          <option v-for="user in users" :key="user.id" :value="user.id">
            {{ user.displayName }}
          </option>
        </select>
        <label class="check">
          <input v-model="filters.includeIsolated" type="checkbox" />
          显示未关联
        </label>
        <button class="btn btn-primary" type="submit">查询</button>
        <button class="btn" type="button" @click="resetFilters">重置</button>
      </form>

      <div v-if="focusText" class="focus-bar">
        <span>聚焦：{{ focusText }}</span>
        <button class="btn btn-sm btn-ghost" type="button" @click="clearFocus">取消聚焦</button>
      </div>
    </section>

    <section class="card graph-card">
      <div class="graph-head">
        <div>
          <div class="card-title">关联关系</div>
          <div class="card-hint">
            节点 {{ view?.nodes.length ?? 0 }} · 边 {{ view?.edges.length ?? 0 }}
          </div>
        </div>
        <div class="legend">
          <span class="legend-item"><i class="dot dot-project" />项目</span>
          <span class="legend-item"><i class="dot dot-contract" />合同</span>
          <span v-for="(color, code) in RELATION_COLORS" :key="code" class="legend-item">
            <i class="line" :style="{ background: color }" />
            {{ label(CONTRACT_RELATION_TYPES, String(code)) }}
          </span>
        </div>
      </div>

      <div v-if="view?.truncated" class="inline-note warn" style="margin-bottom: 10px">
        已截断：当前筛选条件命中节点或边超过上限（200 节点 / 500 边），请增加筛选条件。
      </div>

      <div class="graph-wrap">
        <div ref="canvasEl" class="graph-canvas" />
        <div v-if="loading" class="graph-overlay">加载中…</div>
        <div v-else-if="error" class="graph-overlay">
          <strong>加载失败</strong>
          {{ error }}
          <div style="margin-top: 10px">
            <button class="btn" type="button" @click="load">重试</button>
          </div>
        </div>
        <div v-else-if="!view || view.nodes.length === 0" class="graph-overlay">
          <strong>{{ hasFilters ? '筛选条件下无关联数据' : '暂无关联数据' }}</strong>
          <template v-if="!hasFilters">在项目详情或合同详情中建立关联后，这里会显示关系网络。</template>
          <template v-else>试试放宽筛选条件或取消聚焦。</template>
        </div>
      </div>
    </section>

    <aside v-if="selectedNode || selectedEdge" class="graph-drawer">
      <div class="drawer-head">
        <strong>{{ selectedNode ? '节点详情' : '关联详情' }}</strong>
        <button class="btn btn-sm btn-ghost" type="button" @click="clearSelection">关闭</button>
      </div>

      <div v-if="selectedNode" class="drawer-body">
        <div class="drawer-title">
          <span class="tag tag-plain">{{ selectedNode.kind === 'PROJECT' ? '项目' : '合同' }}</span>
          <strong>{{ selectedNode.name }}</strong>
        </div>
        <div class="page-sub mono">{{ selectedNode.code }}</div>
        <dl class="kv-list">
          <div>
            <dt>类型</dt>
            <dd>
              {{
                selectedNode.kind === 'PROJECT'
                  ? label(PROJECT_TYPES, selectedNode.subType)
                  : label(CONTRACT_TYPES, selectedNode.subType)
              }}
            </dd>
          </div>
          <div>
            <dt>状态</dt>
            <dd>
              {{
                selectedNode.kind === 'PROJECT'
                  ? label(PROJECT_STATUS, selectedNode.status)
                  : label(CONTRACT_STATUS, selectedNode.status)
              }}
            </dd>
          </div>
          <div v-if="selectedNode.direction">
            <dt>收付方向</dt>
            <dd>{{ label(CONTRACT_DIRECTIONS, selectedNode.direction) }}</dd>
          </div>
          <div v-if="selectedNode.kind === 'CONTRACT'">
            <dt>有效金额</dt>
            <dd><MoneyText :value="selectedNode.amount" /></dd>
          </div>
        </dl>
        <button class="btn btn-primary" type="button" @click="openNode">进入详情</button>
      </div>

      <div v-else-if="selectedEdge && selectedEdgeNodes" class="drawer-body">
        <div class="drawer-title">
          <span class="tag tag-blue tag-plain">
            {{ label(CONTRACT_RELATION_TYPES, selectedEdge.relationType) }}
          </span>
          <strong>项目 - 合同关联</strong>
        </div>
        <dl class="kv-list">
          <div>
            <dt>项目</dt>
            <dd>
              <RouterLink :to="`/projects/${selectedEdgeNodes.project?.bizId}`">
                {{ selectedEdgeNodes.project?.code }} {{ selectedEdgeNodes.project?.name }}
              </RouterLink>
            </dd>
          </div>
          <div>
            <dt>合同</dt>
            <dd>
              <RouterLink :to="`/contracts/${selectedEdgeNodes.contract?.bizId}`">
                {{ selectedEdgeNodes.contract?.code }} {{ selectedEdgeNodes.contract?.name }}
              </RouterLink>
            </dd>
          </div>
          <div>
            <dt>分配金额</dt>
            <dd><MoneyText :value="selectedEdge.allocatedAmount" /></dd>
          </div>
          <div>
            <dt>分配比例</dt>
            <dd>
              {{
                selectedEdge.allocatedRatio === null || selectedEdge.allocatedRatio === undefined
                  ? '—'
                  : `${(Number(selectedEdge.allocatedRatio) * 100).toFixed(2)}%`
              }}
            </dd>
          </div>
          <div>
            <dt>合同有效金额</dt>
            <dd><MoneyText :value="selectedEdge.contractAmount" /></dd>
          </div>
          <div>
            <dt>边权金额</dt>
            <dd><MoneyText :value="selectedEdge.weight" /></dd>
          </div>
        </dl>
      </div>
    </aside>
  </div>
</template>

<style scoped>
.focus-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 10px;
  padding: 8px 10px;
  border-radius: var(--radius-sm);
  background: var(--accent-soft);
  color: var(--accent-strong);
  font-size: 12.5px;
}

.graph-card {
  position: relative;
}

.graph-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
}

.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  color: var(--muted);
  font-size: 11.5px;
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  display: inline-block;
}

.dot-project {
  background: #1d4ed8;
}

.dot-contract {
  background: #ffffff;
  border: 2px solid #15803d;
}

.line {
  width: 16px;
  height: 3px;
  border-radius: 2px;
  display: inline-block;
}

.graph-wrap {
  position: relative;
  min-height: 560px;
}

.graph-canvas {
  width: 100%;
  height: 560px;
  border: 1px solid var(--line-soft);
  border-radius: var(--radius);
  background:
    linear-gradient(180deg, rgba(15, 118, 110, 0.03), transparent 32%),
    repeating-linear-gradient(0deg, transparent 0 23px, rgba(13, 31, 45, 0.025) 23px 24px),
    repeating-linear-gradient(90deg, transparent 0 23px, rgba(13, 31, 45, 0.025) 23px 24px);
}

.graph-overlay {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  text-align: center;
  color: var(--muted);
  background: rgba(244, 246, 245, 0.72);
  border-radius: var(--radius);
  pointer-events: none;
}

.graph-overlay .btn {
  pointer-events: auto;
}

.graph-drawer {
  position: fixed;
  right: 18px;
  top: 82px;
  bottom: 18px;
  width: 330px;
  z-index: 40;
  display: flex;
  flex-direction: column;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--shadow);
  overflow: auto;
}

.drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px;
  border-bottom: 1px solid var(--line-soft);
}

.drawer-body {
  padding: 14px;
}

.drawer-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}

.kv-list {
  margin: 14px 0;
  display: grid;
  gap: 10px;
}

.kv-list > div {
  display: grid;
  grid-template-columns: 86px 1fr;
  gap: 8px;
  align-items: baseline;
}

.kv-list dt {
  color: var(--muted);
  font-size: 12px;
}

.kv-list dd {
  margin: 0;
  font-size: 13px;
  word-break: break-all;
}

@media (max-width: 900px) {
  .graph-drawer {
    left: 18px;
    width: auto;
  }
}
</style>
