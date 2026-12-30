import api from './request'

// ===== 任务中心：统一自动化任务的启停 / 立即执行 / cron 调整 =====

export function listScheduledTasks(params = {}) {
  return api.get('/scheduled-tasks', { params: { page: 1, size: 200, ...params } })
}

export function toggleScheduledTask(taskKey, enabled) {
  return api.put(`/scheduled-tasks/${taskKey}/toggle`, null, { params: { enabled } })
}

export function updateScheduledTaskCron(taskKey, cron) {
  return api.put(`/scheduled-tasks/${taskKey}/cron`, null, { params: { cron } })
}

export function runScheduledTask(taskKey) {
  return api.post(`/scheduled-tasks/${taskKey}/run`)
}
