// Local-only browser acceptance. This entry is built by the opt-in JUnit
// harness, never imported by the application. No provider or third-party UI.
import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import Accounts from '@/views/accounts/Index.vue'

const delay = ms => new Promise(resolve => setTimeout(resolve, ms))
const visible = el => el && el.getClientRects().length && getComputedStyle(el).visibility === 'visible'
const button = name => [...document.querySelectorAll('button')].find(b => visible(b) && b.innerText.trim() === name)
async function until(test, reason) {
  for (let n = 0; n < 200; n++) {
    const result = test()
    if (result) return result
    await delay(50)
  }
  throw new Error(reason)
}
async function press(name, reason) {
  const b = await until(() => {
    const el = button(name)
    return el && !el.disabled && el
  }, reason)
  b.click()
}
async function open() {
  await press('添加账号', 'open')
  const field = await until(() => [...document.querySelectorAll('input')].find(e => visible(e) && e.placeholder === '如：账号A'), 'input')
  field.value = 'Local fixture'
  field.dispatchEvent(new Event('input', { bubbles: true }))
  await press('生成二维码', 'create')
  await until(() => [...document.querySelectorAll('img.qr-image')].some(i => visible(i) && i.complete && i.naturalWidth === 1), 'image')
  if (!button('生成二维码')?.disabled) throw new Error('duplicate')
}
async function smoke() {
  if (location.hostname !== '127.0.0.1') return
  const app = createApp(Accounts).use(ElementPlus)
  app.mount('#app')
  await open()
  await press('取消登录', 'cancel')
  await until(() => !document.querySelector('.el-dialog__body'), 'closed')
  await open()
  await until(() => document.body.innerText.includes('已扫码，请在手机上确认'), 'scanned')
  await until(() => document.body.innerText.includes('二维码登录成功！账号已添加'), 'success')
  await until(() => !document.querySelector('.el-dialog__body') && document.body.innerText.includes('Synthetic local account'), 'refreshed')
  app.unmount()
}
if (location.hostname === '127.0.0.1') {
  smoke().then(() => 'passed', err => /^[a-z]+$/.test(err.message) ? err.message : 'error')
    .then(state => fetch('/smoke/' + state, { method: 'POST' }))
}
