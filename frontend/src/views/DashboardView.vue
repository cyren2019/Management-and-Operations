<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { contractApi, projectApi } from '../api'
import type { Contract, Project } from '../api/types'
import MoneyText from '../components/MoneyText.vue'
import StatusTag from '../components/StatusTag.vue'
import { can } from '../stores/auth'
import { fmtDate, fmtDateTime } from '../lib/format'
import {
  CONTRACT_DIRECTIONS,
  CONTRACT_STATUS,
  CONTRACT_TYPES,
  PROJECT_STATUS,
  PROJECT_TYPES,
  label,
} from '../lib/labels'

const loading = ref(true)
const stats = reactive({
  projects: 0,
  activeProjects: 0,
  contracts: 0,
  draftContracts: 0,
})
const recentProjects = ref<Project[]>([])
const recentContracts = ref<Contract[]>([])

onMounted(async () => {
  const jobs: Promise<unknown>[] = []
  if (can('project.view')) {
    jobs.push(
      projectApi.list({ size: 5 }).then((page) => {
        stats.projects = page.total
        recentProjects.value = page.items
      }),
      projectApi.list({ status: 'ACTIVE', size: 1 }).then((page) => {
        stats.activeProjects = page.total
      }),
    )
  }
  if (can('contract.view')) {
    jobs.push(
      contractApi.list({ size: 5 }).then((page) => {
        stats.contracts = page.total
        recentContracts.value = page.items
      }),
      contractApi.list({ status: 'DRAFT', size: 1 }).then((page) => {
        stats.draftContracts = page.total
      }),
    )
  }
  await Promise.allSettled(jobs)
  loading.value = false
})
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h1>经营驾驶舱</h1>
        <p class="page-sub">
          根据当前账号的数据范围统计 · {{ new Date().toLocaleDateString('zh-CN') }}
        </p>
      </div>
      <div class="actions">
        <RouterLink v-if="can('project.view')" class="btn" to="/projects">项目管理</RouterLink>
        <RouterLink v-if="can('contract.view')" class="btn" to="/contracts">合同管理</RouterLink>
      </div>
    </div>

    <div class="stat-grid">
      <div class="stat">
        <div class="stat-label">项目总数</div>
        <div class="stat-value">{{ stats.projects }}</div>
        <div class="stat-foot">当前数据范围内</div>
      </div>
      <div class="stat stat-amber">
        <div class="stat-label">执行中项目</div>
        <div class="stat-value">{{ stats.activeProjects }}</div>
        <div class="stat-foot">状态为执行中</div>
      </div>
      <div class="stat stat-blue">
        <div class="stat-label">合同总数</div>
        <div class="stat-value">{{ stats.contracts }}</div>
        <div class="stat-foot">含全部类型与状态</div>
      </div>
      <div class="stat stat-violet">
        <div class="stat-label">草稿合同</div>
        <div class="stat-value">{{ stats.draftContracts }}</div>
        <div class="stat-foot">待补充主体与项目关联</div>
      </div>
    </div>

    <div class="inline-note warn" style="margin-bottom: 18px">
      经营指标（年度目标、承揽额、收入、成本、利润、回款、应收）由指标接口提供，当前 M1 尚未接入；
      下方只展示项目与合同的实时台账数据，空值不显示为 0。
    </div>

    <div
      style="display: grid; grid-template-columns: repeat(auto-fit, minmax(420px, 1fr)); gap: 16px"
    >
      <section v-if="can('project.view')" class="card">
        <div class="card-head">
          <div class="card-title">最近项目</div>
          <RouterLink to="/projects" style="font-size: 12px">全部项目</RouterLink>
        </div>
        <div v-if="loading" class="loading-line">加载中…</div>
        <div v-else-if="recentProjects.length === 0" class="empty">
          <strong>暂无项目</strong>
          新建项目后可在此查看最近更新
        </div>
        <div v-else class="table-wrap">
          <table class="data" style="min-width: 0">
            <thead>
              <tr>
                <th>项目</th>
                <th>类型</th>
                <th>状态</th>
                <th>更新时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="project in recentProjects" :key="project.id">
                <td>
                  <RouterLink :to="`/projects/${project.id}`" class="cell-main">
                    {{ project.projectName }}
                  </RouterLink>
                  <div class="cell-sub mono">{{ project.projectCode }}</div>
                </td>
                <td>{{ label(PROJECT_TYPES, project.projectType) }}</td>
                <td>
                  <StatusTag
                    :status="project.projectStatus"
                    :label="label(PROJECT_STATUS, project.projectStatus)"
                  />
                </td>
                <td class="cell-sub">{{ fmtDateTime(project.updatedAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section v-if="can('contract.view')" class="card">
        <div class="card-head">
          <div class="card-title">最近合同</div>
          <RouterLink to="/contracts" style="font-size: 12px">全部合同</RouterLink>
        </div>
        <div v-if="loading" class="loading-line">加载中…</div>
        <div v-else-if="recentContracts.length === 0" class="empty">
          <strong>暂无合同</strong>
          新建合同后可在此查看最近更新
        </div>
        <div v-else class="table-wrap">
          <table class="data" style="min-width: 0">
            <thead>
              <tr>
                <th>合同</th>
                <th>类型</th>
                <th class="num">有效金额</th>
                <th>状态</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="contract in recentContracts" :key="contract.id">
                <td>
                  <RouterLink :to="`/contracts/${contract.id}`" class="cell-main">
                    {{ contract.contractName }}
                  </RouterLink>
                  <div class="cell-sub mono">
                    {{ contract.contractCode }} ·
                    {{ label(CONTRACT_DIRECTIONS, contract.contractDirection) }}
                  </div>
                </td>
                <td>{{ label(CONTRACT_TYPES, contract.contractType) }}</td>
                <td class="num"><MoneyText :value="contract.currentAmount" /></td>
                <td>
                  <StatusTag
                    :status="contract.contractStatus"
                    :label="label(CONTRACT_STATUS, contract.contractStatus)"
                  />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>

    <section class="card" style="margin-top: 16px">
      <div class="card-head">
        <div class="card-title">本月工作提示</div>
        <div class="card-hint">数据来自当前台账</div>
      </div>
      <div class="card-pad">
        <div class="kv">
          <div>
            <div class="k">待立项项目</div>
            <div class="v">
              在项目列表筛选「待立项」，补齐负责人与客户后执行立项。
            </div>
          </div>
          <div>
            <div class="k">草稿合同</div>
            <div class="v">
              草稿合同需先关联项目才能生效；生效后金额变更走审批。
            </div>
          </div>
          <div>
            <div class="k">项目进度</div>
            <div class="v">
              项目经理可在项目详情「进度」页签按月更新，归档后不可再更新。
            </div>
          </div>
          <div>
            <div class="k">当前日期</div>
            <div class="v">{{ fmtDate(new Date().toISOString()) }}</div>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>
