<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { attachmentApi } from '../api'
import type { Attachment } from '../api/types'
import { fmtDateTime, fmtSize } from '../lib/format'
import { toast } from '../stores/toast'

const props = withDefaults(
  defineProps<{
    bizType: string
    bizId: number
    canEdit?: boolean
  }>(),
  { canEdit: false },
)

const items = ref<Attachment[]>([])
const loading = ref(false)
const uploading = ref(false)
const error = ref('')
const pendingDelete = ref<number | null>(null)

async function load() {
  if (!props.bizId) return
  loading.value = true
  error.value = ''
  try {
    items.value = await attachmentApi.list(props.bizType, props.bizId)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '附件加载失败'
  } finally {
    loading.value = false
  }
}

async function onPick(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (file.size > 20 * 1024 * 1024) {
    toast('文件超过 20 MB 限制', 'error')
    return
  }
  uploading.value = true
  try {
    await attachmentApi.upload(props.bizType, props.bizId, file)
    toast('附件已上传')
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '上传失败', 'error')
  } finally {
    uploading.value = false
  }
}

async function remove(id: number) {
  try {
    await attachmentApi.remove(id)
    toast('附件已删除')
    pendingDelete.value = null
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '删除失败', 'error')
  }
}

onMounted(load)
watch(() => [props.bizType, props.bizId], load)
</script>

<template>
  <div>
    <div v-if="canEdit" class="attach-drop">
      <label style="cursor: pointer">
        <input type="file" :disabled="uploading" @change="onPick" />
        <span v-if="uploading">上传中…</span>
        <span v-else>点击选择文件上传，单文件不超过 20 MB<br />相同内容会自动去重</span>
      </label>
    </div>

    <div v-if="error" class="form-error" style="margin-top: 12px">{{ error }}</div>
    <div v-else-if="loading" class="loading-line">加载中…</div>
    <div v-else-if="items.length === 0" class="empty" style="padding: 26px">
      <strong>暂无附件</strong>
      上传合同、验收单、图纸等项目资料
    </div>
    <div v-else class="attach-list">
      <div v-for="item in items" :key="item.id" class="attach-row">
        <div>
          <div class="attach-name">{{ item.fileName }}</div>
          <div class="attach-meta">
            {{ fmtSize(item.sizeBytes) }} · {{ fmtDateTime(item.createdAt) }} ·
            <span class="mono">{{ item.contentHash.slice(0, 10) }}</span>
          </div>
        </div>
        <div class="row-actions">
          <a class="btn btn-sm" :href="`/api/attachments/${item.id}/download`">下载</a>
          <template v-if="canEdit">
            <template v-if="pendingDelete === item.id">
              <button class="btn btn-sm btn-danger" type="button" @click="remove(item.id)">
                确认删除
              </button>
              <button class="btn btn-sm" type="button" @click="pendingDelete = null">取消</button>
            </template>
            <button
              v-else
              class="btn btn-sm btn-ghost"
              type="button"
              @click="pendingDelete = item.id"
            >
              删除
            </button>
          </template>
        </div>
      </div>
    </div>
  </div>
</template>
