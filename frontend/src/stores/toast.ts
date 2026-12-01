import { reactive } from 'vue'

export type ToastKind = 'success' | 'error' | 'info'

export interface ToastItem {
  id: number
  message: string
  kind: ToastKind
}

let seq = 0

export const toasts = reactive<ToastItem[]>([])

export function toast(message: string, kind: ToastKind = 'success') {
  const id = ++seq
  toasts.push({ id, message, kind })
  window.setTimeout(() => {
    const index = toasts.findIndex((item) => item.id === id)
    if (index >= 0) toasts.splice(index, 1)
  }, kind === 'error' ? 6000 : 3500)
}

export function dismissToast(id: number) {
  const index = toasts.findIndex((item) => item.id === id)
  if (index >= 0) toasts.splice(index, 1)
}
