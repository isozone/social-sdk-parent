// Run from the web package with node tests/account-dialog-state.cjs.
// Use the actual Vue handler bodies, with only fake requests, timers and notices.
const fs=require('node:fs'), {ref,watch}=require('vue'), assert=require('node:assert/strict'),vm=require('node:vm')
const src=fs.readFileSync(require('node:path').join(__dirname, '../src/views/accounts/Index.vue'),'utf8')
const cut=(start,end)=>{const from=src.indexOf(start); const to=src.indexOf(end,from); assert.ok(from>0&&to>from);return src.slice(from,to)}
const script=[
  cut('const showReloginDialog = ref(', 'const submitting = ref('),
  cut('const qrForm = ref(', '// ==================== 详情抽屉'),
  cut('watch([showLoginDialog, loginMode]', 'onMounted(loadAccounts)'),
  'Object.assign(state,{qrForm,qrState,loginMode,showLoginDialog,showReloginDialog,reloginForm,reloginState,reloginAccount,handleQrLogin,cancelQrLogin,cancelRelogin})'
].join('\n')
let destroyed,success=0,loads=0;const messages={success(){success++},info(){},warning(){}};
const state={},timers=new Map(),get=[],post=[];let id=0;
const inject=arr=>()=>new Promise(resolve=>arr.push(data=>resolve({success:true,data})))
const discarded=[], generations=[]
const ctx={loadGeneration:0,crypto:require('node:crypto').webcrypto,state,ref,watch,loginForm:ref({}),ElMessage:messages,onUnmounted:fn=>destroyed=fn,loadAccounts:async()=>{loads++},
api:{
  get:(_,config)=>{generations.push(config.headers['X-Sdk-Dialog-Generation']);return inject(get)()},
  post:(_,body,config)=>{generations.push(config.headers['X-Sdk-Dialog-Generation']);return inject(post)()},
  delete:async(_,config)=>{discarded.push(config.params.sessionId)}
},setInterval:(fn,ms)=>{assert.equal(ms,3000);timers.set(++id,fn);return id},clearInterval:k=>timers.delete(k)}
vm.runInNewContext(script,ctx,{timeout:900,contextCodeGeneration:{strings:false,wasm:false}})
const tick=()=>new Promise(r=>setImmediate(r)), fire=()=>{assert.equal(timers.size,1);return [...timers.values()][0]()};
const begin=(n)=>{state.showLoginDialog.value=true;state.qrForm.value.accountName=n;return state.handleQrLogin()}
const waiting=n=>({status:'WAITING',sessionId:n,owned:true,qrCodeDataUrl:'synthetic'}),ok=n=>({status:'SUCCESS',sessionId:n})
;(async()=>{
  const first=begin('a');await state.handleQrLogin();assert.equal(post.length,1);
  state.showLoginDialog.value=false; const next=begin('b');post.shift()(ok('a'));await first;
  assert.equal(success,0);assert.equal(state.qrState.value.submitting,true);assert.equal(state.showLoginDialog.value,true);
  post.shift()(waiting('b'));await next; await state.handleQrLogin(); assert.equal(post.length,0); const stale=fire();await fire();assert.equal(get.length,1)
  state.loginMode.value='other';assert.equal(timers.size,0);
  state.loginMode.value='qr';get.shift()(ok('b'));await stale;assert.equal(success,0);assert.equal(loads,0)
  const fresh=begin('c');post.shift()(waiting('c'));await fresh;
  const wrong=fire();get.shift()(ok('a'));await wrong;assert.equal(success,0)
  const good=fire();get.shift()(ok('c'));await good;assert.equal(success,1);assert.equal(loads,1);assert.equal(timers.size,0)
  state.reloginAccount({id:11,accountName:'A'});post.shift()(waiting('a'));await tick();const old=fire()
  state.reloginAccount({id:12,accountName:'B'});assert.equal(timers.size,0);post.shift()(waiting('b'));await tick()
  get.shift()(ok('a'));await old;assert.equal(loads,1);assert.equal(state.showReloginDialog.value,true);
  assert.equal(state.reloginState.value.sessionId,'b');const pending=fire();destroyed();get.shift()(ok('b'));await pending
  assert.equal(loads,1);assert.equal(timers.size,0)
  assert.notEqual(generations[0],generations[1]);assert.equal(generations[1],generations[2])
  assert.deepEqual(discarded,['b','a','b'])
  console.log('owned generation correlation, cancellation and cleanup passed')
  console.log('Vue dialog fixture passed: duplicate, close/reopen, late creation, overlapping poll, tab change, wrong session, normal login, different account, unmount')
})().catch(e=>{console.error('fixture failed',e.name,String(e.message).slice(0,60),e.stack.split('\n').find(x=>x.includes('account-dialog-state')));process.exit(1)})
