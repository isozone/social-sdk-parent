import { ref, reactive } from 'vue'
import { ElMessage } from 'element-plus'

/**
 * 列表页统一分页取数。
 * 目标：消除各页面手写 page/size/total + try/finally 的重复实现
 * （此前同一逻辑在 5 个页面里各写了一遍，且默认值不一致导致行为不统一）。
 *
 * @param fetcher (params) => Promise<ApiResponse>，params 含 page/size 及额外查询条件
 * @param opts    { size, immediate, mapRecords, onError }
 */
export function usePagedFetch(fetcher, opts = {}) {
  const size = opts.size || 20
  const query = reactive({ ...(opts.defaults || {}) })
  const page = ref(1)
  const pageSize = ref(size)
  const total = ref(0)
  const records = ref([])
  const loading = ref(false)

  async function load() {
    loading.value = true
    try {
      const res = await fetcher({ page: page.value, size: pageSize.value, ...cleanQuery() })
      const data = res && res.data
      // 兼容后端两种返回：Page 对象（records/total）与裸数组
      let list = Array.isArray(data) ? data : (data && data.records) || []
      if (opts.mapRecords) list = opts.mapRecords(list)
      records.value = list
      total.value = Array.isArray(data) ? list.length : ((data && data.total) ?? list.length)
      return res
    } catch (e) {
      records.value = []
      total.value = 0
      const msg = e?.response?.data?.message || e?.message || '加载失败'
      if (opts.onError) opts.onError(e)
      else ElMessage.error(msg)
      throw e
    } finally {
      loading.value = false
    }
  }

  function cleanQuery() {
    const out = {}
    Object.keys(query).forEach(k => {
      const v = query[k]
      if (v !== '' && v !== null && v !== undefined) out[k] = v
    })
    return out
  }

  /** 条件变更后重新查询：回到第一页，避免停在越界页看到空列表。 */
  function search() {
    page.value = 1
    return load()
  }

  function onPageSizeChange() {
    page.value = 1
    return load()
  }

  return { query, page, pageSize, total, records, loading, load, search, onPageSizeChange }
}
