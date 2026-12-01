import { reactive } from 'vue'
import { authApi } from '../api'
import { ensureCsrf } from '../api/http'
import type { Me } from '../api/types'

interface AuthState {
  user: Me | null
  loaded: boolean
  loading: boolean
}

export const auth = reactive<AuthState>({
  user: null,
  loaded: false,
  loading: false,
})

let pending: Promise<void> | null = null

export async function ensureLoaded(force = false): Promise<void> {
  if (auth.loaded && !force) return
  pending ??= (async () => {
    auth.loading = true
    try {
      auth.user = await authApi.me()
    } catch {
      auth.user = null
    } finally {
      auth.loading = false
      auth.loaded = true
      pending = null
    }
  })()
  await pending
}

export async function login(username: string, password: string): Promise<Me> {
  const user = await authApi.login(username, password)
  auth.user = user
  auth.loaded = true
  await ensureCsrf(true)
  return user
}

export async function logout(): Promise<void> {
  try {
    await authApi.logout()
  } finally {
    clearAuth()
    await ensureCsrf(true).catch(() => undefined)
  }
}

export function clearAuth(): void {
  auth.user = null
  auth.loaded = true
}

export function can(code: string | null | undefined): boolean {
  if (!code) return true
  return auth.user?.permissions.includes(code) ?? false
}

export function canAny(codes: string[]): boolean {
  return codes.some((code) => can(code))
}
