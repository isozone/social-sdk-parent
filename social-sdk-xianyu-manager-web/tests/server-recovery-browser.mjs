// Standalone loopback-only server acceptance; never imported by the normal web build.
// The separate test origin/profile contains no user's information.
if (location.hostname !== '127.0.0.1' || location.hash !== '#/app/accounts') throw new Error('fixture')
localStorage.setItem('token','LOCAL_FIXTURE_A') // recognized only by the test JwtUtils mock
const pause = ms => new Promise(r => setTimeout(r,ms))
async function wait(check,name) {
  for(let i=0;i<220;i++) {
    if(check()) return
    await pause(50)
  }
  throw new Error(name)
}
const text = value => document.body.innerText.includes(value)
const verify = () => [...document.querySelectorAll('button')].find(b=>b.getClientRects().length && b.innerText.trim()==='验证原账号')
async function check() {
  await import('../src/main.js')
  await wait(()=>text('未提交 1 笔') && text('已发待回执 1 笔') && text('需核对 1 笔') && verify(),'paused')
  verify().click()
  await wait(()=>document.querySelector('.qr-image')?.naturalWidth===1,'image')
  await wait(()=>text('已扫码，请在手机上确认'),'scanned')
  await wait(()=>text('原账号已核验') && !verify() && text('需核对 1 笔') && text('已发待回执 1 笔'),'ready')
  if (location.hash !== '#/app/accounts') throw new Error('unexpected')
}
check().then(()=> 'passed',e=> /^[a-z]+$/.test(e.message)?e.message:'error')
  .then(result=>fetch('/smoke/'+result,{method:'POST'}))
