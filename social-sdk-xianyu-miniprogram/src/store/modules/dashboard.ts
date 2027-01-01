// Dashboard Store - 对齐后端 /api/monitor/dashboard 真实结构
import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import type { DashboardData } from '@/types/dashboard'
import { api } from '@/api/request'

export const useDashboardStore = defineStore('dashboard', () => {
  const data = ref<DashboardData | null>(null)
  const loading = ref(false)
  const lastRefreshedAt = ref<number>(0)
  const CACHE_TTL = 30_000

  const overview = computed(() => data.value?.overview ?? {}) as any
  const accounts = computed(() => data.value?.accounts ?? [])
  const orderTrend = computed(() => data.value?.orderTrend ?? [])
  const messageActivity = computed(() => data.value?.messageActivity ?? [])
  const accountStatus = computed(() => data.value?.accountStatus ?? [])
  const ruleHitStats = computed(() => data.value?.ruleHitStats ?? [])

  async function refresh(accountId?: number) {
    if (data.value && Date.now() - lastRefreshedAt.value < CACHE_TTL) return
    loading.value = true
    try {
      const res = await api.get<DashboardData>('/api/mini/monitor/dashboard', accountId ? { accountId } : undefined, false)
      if (res && res.overview) data.value = res
      lastRefreshedAt.value = Date.now()
    } catch (e) { console.error('dashboard refresh', e) } finally {
      loading.value = false
    }
  }

  async function fetchAccountStats(accountId?: number) {
    return api.get<any>('/api/mini/monitor/accounts', accountId ? { accountId } : undefined, false)
  }

  return {
    data, loading, lastRefreshedAt, overview, accounts, orderTrend, messageActivity, accountStatus, ruleHitStats,
    refresh, fetchAccountStats,
  }
})