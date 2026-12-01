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
  CONTRACT_LINK_TYPES,
  CONTRACT_STATUS,
  CONTRACT_TYPES,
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
  contractStatus: text(route.query.contractStatus),
  ownerId: num(route.query.ownerId),
  includeIsolated: route.query.includeIsolated === 'true',
})

const focusContractId = ref<number | null>(num(route.query.contractId))
const focusText = computed(() => {
  if (!focusContractId.value) return ''
  const node = view.value?.nodes.find((item) => item.bizId === focusContractId.value)
  return node ? `合同 ${node.code} ${node.name}` : `合同 #${focusContractId.value}`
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
    outsourcing: nodeMap.value.get(selectedEdge.value.source) ?? null,
    contracting: nodeMap.value.get(selectedEdge.value.target) ?? null,
  }
})

const hasFilters = computed(() =>
  Boolean(
    filters.keyword ||
      filters.contractStatus ||
      filters.ownerId ||
      focusContractId.value,
  ),
)

const CONTRACT_COLORS: Record<string, string> = {
  SALES: '#1d4ed8',
  OUTSOURCE: '#a2590b',
}

const RELATION_COLORS: Record<string, string> = {
  OUTSOURCE_OF: '#a2590b',
}

function shortName(value: string, max: number): string {
  return value.length > max ? `${value.slice(0, max)}…` : value
}

function buildData(current: GraphView): GraphData {
  const width = canvasEl.value?.clientWidth || 900
  const height = canvasEl.value?.clientHeight || 560
  const contracting = current.nodes.filter((node) => node.subType === 'SALES')
  const outsourcing = current.nodes.filter((node) => node.subType !== 'SALES')
  const contractingIndex = new Map<string, number>()
  const outsourcingIndex = new Map<string, number>()

  function layout(group: GraphNode[], x: number, spacing: number, indexMap: Map<string, number>): NodeData[] {
    return group.map((node, index) => {
      indexMap.set(node.id, index)
      const total = group.length
      const gap = total > 1 ? Math.min(spacing, (height - 120) / (total - 1)) : 0
      const y = height / 2 + (index - (total - 1) / 2) * gap
      const color = CONTRACT_COLORS[node.subType] ?? '#64757f'
      return {
        id: node.id,
        type: 'rect',
        data: node as unknown as Record<string, unknown>,
        style: {
          x,
          y,
          size: [150, 36],
          radius: 6,
          fill: '#ffffff',
          stroke: color,
          lineWidth: 2,
          labelText: shortName(node.name, 12),
          labelPlacement: 'center',
          labelFill: color,
          labelFontSize: 10,
          labelBackground: false,
        },
      }
    })
  }

  const nodes: NodeData[] = [
    ...layout(contracting, width * 0.3, 60, contractingIndex),
    ...layout(outsourcing, width * 0.7, 56, outsourcingIndex),
  ]

  const maxWeight = Math.max(
    1,
    ...current.edges.map((edge) => Math.max(0, Number(edge.weight) || 0)),
  )
  const edges: EdgeData[] = current.edges.map((edge) => {
    const weight = Math.max(0, Number(edge.weight) || 0)
    const ratio = Math.log10(1 + weight) / Math.log10(1 + maxWeight)
    const variant = ((outsourcingIndex.get(edge.source) ?? 0) +
      (contractingIndex.get(edge.target) ?? 0)) % 3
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
        labelText: `${label(CONTRACT_LINK_TYPES, edge.relationType)} · ${fmtMoney(edge.weight)}`,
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
  if (filters.contractStatus) query.contractStatus = filters.contractStatus
  if (filters.ownerId) query.ownerId = String(filters.ownerId)
  if (filters.includeIsolated) query.includeIsolated = 'true'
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
      contractStatus: filters.contractStatus || undefined,
      ownerId: filters.ownerId,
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
  filters.contractStatus = ''
  filters.ownerId = null
  filters.includeIsolated = false
  focusContractId.value = null
  applyFilters()
}

function clearFocus() {
  focusContractId.value = null
  applyFilters()
}

function openNode() {
  if (!selectedNode.value) return
  void router.push(`/contracts/${selectedNode.value.bizId}`)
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
          承揽合同与外委合同的外委来源关联。箭头由外委指向承揽，边宽按外委分配金额缩放；点击节点或边查看详情。
        </p>
      </div>
    </div>

    <section class="card">
      <form class="filters" @submit.prevent="applyFilters">
        <input
          v-model="filters.keyword"
          class="input grow"
          placeholder="合同编码或名称"
        />
        <select v-model="filters.contractStatus" class="select">
          <option value="">全部合同状态</option>
          <option v-for="(name, code) in CONTRACT_STATUS" :key="code" :value="code">{{ name }}</option>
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
          <div class="card-title">合同关系</div>
          <div class="card-hint">
            节点 {{ view?.nodes.length ?? 0 }} · 边 {{ view?.edges.length ?? 0 }}
          </div>
        </div>
        <div class="legend">
          <span class="legend-item">
            <i class="dot" :style="{ background: CONTRACT_COLORS.SALES }" />承揽
          </span>
          <span class="legend-item">
            <i class="dot" :style="{ background: CONTRACT_COLORS.OUTSOURCE }" />外委
          </span>
          <span class="legend-item">
            <i class="line" :style="{ background: RELATION_COLORS.OUTSOURCE_OF }" />外委来源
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
          <strong>{{ hasFilters ? '筛选条件下无关联数据' : '暂无合同关联' }}</strong>
          <template v-if="!hasFilters">在外委合同中关联承揽合同后，这里会显示关系网络。</template>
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
          <span class="tag tag-plain">合同</span>
          <strong>{{ selectedNode.name }}</strong>
        </div>
        <div class="page-sub mono">{{ selectedNode.code }}</div>
        <dl class="kv-list">
          <div>
            <dt>类型</dt>
            <dd>{{ label(CONTRACT_TYPES, selectedNode.subType) }}</dd>
          </div>
          <div>
            <dt>状态</dt>
            <dd>{{ label(CONTRACT_STATUS, selectedNode.status) }}</dd>
          </div>
          <div v-if="selectedNode.direction">
            <dt>收付方向</dt>
            <dd>{{ label(CONTRACT_DIRECTIONS, selectedNode.direction) }}</dd>
          </div>
          <div>
            <dt>有效金额</dt>
            <dd><MoneyText :value="selectedNode.amount" /></dd>
          </div>
        </dl>
        <button class="btn btn-primary" type="button" @click="openNode">进入详情</button>
      </div>

      <div v-else-if="selectedEdge && selectedEdgeNodes" class="drawer-body">
        <div class="drawer-title">
          <span class="tag tag-blue tag-plain">
            {{ label(CONTRACT_LINK_TYPES, selectedEdge.relationType) }}
          </span>
          <strong>合同关联</strong>
        </div>
        <dl class="kv-list">
          <div>
            <dt>外委合同</dt>
            <dd>
              <RouterLink :to="`/contracts/${selectedEdgeNodes.outsourcing?.bizId}`">
                {{ selectedEdgeNodes.outsourcing?.code }} {{ selectedEdgeNodes.outsourcing?.name }}
              </RouterLink>
            </dd>
          </div>
          <div>
            <dt>承揽合同</dt>
            <dd>
              <RouterLink :to="`/contracts/${selectedEdgeNodes.contracting?.bizId}`">
                {{ selectedEdgeNodes.contracting?.code }} {{ selectedEdgeNodes.contracting?.name }}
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
            <dt>外委合同金额</dt>
            <dd><MoneyText :value="selectedEdge.contractAmount" /></dd>
          </div>
          <div>
            <dt>边权金额</dt>
            <dd><MoneyText :value="selectedEdge.weight" /></dd>
          </div>
          <div v-if="selectedEdge.description">
            <dt>说明</dt>
            <dd>{{ selectedEdge.description }}</dd>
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
