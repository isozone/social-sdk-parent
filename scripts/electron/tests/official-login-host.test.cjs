'use strict';

// Exercises the real host entry through its native menu callback. All OS and
// Electron objects are local doubles; no Electron process or service is started.
const { EventEmitter } = require('node:events');
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { performance } = require('node:perf_hooks');
const { installOfficialLogin } = require('../src/window/official-login-host');

function fixture() {
  const parent = Object.assign(new EventEmitter(), {
    id:4, webContents:new EventEmitter(), isDestroyed:()=>false, isFocused:()=>true
  });
  const ticket = {
    account:{}, owner:{}, attempt:{}, trustedDevice:true, supportedRuntime:true,
    deadline:performance.now()+90000
  };
  const top = {
    frameTreeNodeId:10, url:'https://www.goofish.com/', origin:'https://www.goofish.com'
  };
  const frame = {
    frameTreeNodeId:11, parent:top,
    url:'https://passport.goofish.com/', origin:'https://passport.goofish.com'
  };
  top.frames=[frame];
  const events = [], childList = [], links = [], menus = [];
  const modal = {
    handle:{}, visible:true, title:'保持登录状态',
    buttons: ['不保持 （8秒后自动选择）', '保持'].map(name => ({
      role:'button', visible:true, enabled:true, name, handle:{}
    }))
  };
  const initial = {phase:'waiting-for-scan',challenge:false,userConfirmed:false,dialog:null};
  const replies = {};
  const receipt = {};
  const endpoint = {
    bound:(t, h)=>t===ticket && h.windowId===5 && h.tabId===6 && h.topNode===10 && h.loginNode===11,
    prompt:()=>initial,
    onChange:fn=>{replies.update=fn;},
    dispose:()=>events.push('disposed'),
    pressKeepIfUnchanged(t, h, d, b) {
      if (!this.bound(t,h) || d!==modal.handle || b!==modal.buttons[1].handle) return null;
      events.push('keep');
      return receipt;
    },
    choiceReceipt:()=>replies.choice,
    sdkReceipt:()=>replies.sdk
  };
  const authority = {
    reserve:()=>ticket, current:t=>t===ticket, claimWindow:()=>endpoint,
    release:()=>events.push('released')
  };
  const isolated = Object.assign(new EventEmitter(), {
    isPersistent:()=>false, setPermissionCheckHandler:fn=>{isolated.check=fn;},
    setPermissionRequestHandler:fn=>{isolated.request=fn;}
  });
  const electron = {
    app:new EventEmitter(),
    Menu:{getApplicationMenu:()=>({append:item=>menus.push(item)}), setApplicationMenu:()=>{}},
    MenuItem:class {constructor(config) { Object.assign(this,config); }},
    dialog:{showMessageBox:async (p,options)=>{
      assert.equal(p,parent);
      assert.equal(options.defaultId,0);
      assert.equal(options.cancelId,0);
      return {response:1};
    }},
    session:{defaultSession:{},fromPartition:(name,options)=>{
      assert.ok(name.startsWith('official-login-'));
      assert.equal(options.cache,false);
      return isolated;
    }},
    BrowserWindow:class extends EventEmitter {
      constructor(options) {
        super(); this.options=options;this.id=5;
        this.webContents=Object.assign(new EventEmitter(),{
          id:6,mainFrame:top,setWindowOpenHandler:fn=>{this.popup=fn;}
        });
        childList.push(this);
      }
      loadURL(url) { links.push(url); }
      isVisible() { return this.visible===true; }
      isFocused() { return this.visible===true; }
      show() { this.visible=true; this.emit('focus'); }
      destroy() { this.closed=true; this.emit('closed'); }
      isDestroyed() { return !!this.closed; }
    }
  };
  function setup(provider=authority) {return installOfficialLogin(electron,()=>parent,provider);}
  function scan() {
    Object.assign(initial,{phase:'scanned',userConfirmed:true,dialog:modal});
    replies.update?.();
  }
  return {parent,ticket,top,frame,authority,events,links,menus,electron,isolated,
    endpoint,receipt,replies,childList,initial,setup,scan,start:()=>menus[0].submenu[0].click()};
}

test('production default: no menu action, no navigation, no backend side effects', async()=>{
  const f=fixture(), host=f.setup(null);
  assert.equal((await host.open()).phase,'unavailable');
  assert.equal(f.menus.length,0);
  assert.deepEqual(f.links,[]);
});

test('owner cancellation, unsupported runtime, invalid account, persisted partition: no navigation',async()=>{
  for (const change of [
    f=>{f.electron.dialog.showMessageBox=async()=>({response:0});},
    f=>{f.ticket.supportedRuntime=false;}, f=>{f.ticket.account=1;},
    f=>{f.isolated.isPersistent=()=>true;}, f=>{f.authority.current=()=>false;},
    f=>{f.parent.isFocused=()=>false;}
  ]) {
    const f=fixture(); change(f); const host=f.setup();
    await f.start(); assert.deepEqual(f.links,[]); host.cancel();
  }
});

test('entry → isolated window → real binding policy → distinct verified choice and SDK result',async t=>{
  const f=fixture(),host=f.setup();t.after(host.cancel);
  assert.equal((await f.start()).phase,'armed');
  const child=f.childList[0],prefs=child.options.webPreferences;
  assert.equal(child.options.parent,f.parent);
  assert.equal(prefs.preload,undefined);
  assert.equal(prefs.session,f.isolated);
  assert.ok(prefs.sandbox && prefs.contextIsolation && prefs.webSecurity);
  assert.ok(!prefs.nodeIntegration && !prefs.devTools && !prefs.webviewTag);
  assert.equal(f.isolated.check(),false);
  let allowed;f.isolated.request(null,null,v=>{allowed=v;});assert.equal(allowed,false);
  assert.equal(child.popup().action,'deny');
  let downloads=0; f.isolated.emit('will-download',{preventDefault:()=>downloads++});
  assert.equal(downloads,1);
  await f.start();
  assert.deepEqual(f.links,['https://www.goofish.com/']);
  f.scan();f.scan();assert.deepEqual(f.events,['keep']);
  assert.equal(host.read().sdkLogin,false);
  f.replies.choice={receipt:f.receipt,chosen:'保持',verified:true};
  f.replies.sdk={...f.ticket,account:{},verified:true,revoked:false};
  f.scan();assert.equal(host.read().action,'confirmed');assert.equal(host.read().sdkLogin,false);
  f.replies.sdk={...f.ticket,verified:true,revoked:false};
  f.scan();assert.equal(host.read().sdkLogin,true);
  assert.equal(child.closed,true);
  assert.deepEqual(f.events,['keep','disposed','released']);
  f.scan(); assert.equal(f.events.filter(x=>x==='keep').length,1);
});

for (const [mode, change] of Object.entries({
  'window lost focus':f=>f.childList[0].emit('blur'),
  'user cancels':f=>f.childList[0].destroy(),
  'caller replaced':f=>f.parent.webContents.emit('did-start-navigation'),
  'login document rotated':f=>{f.top.frames=[{...f.frame}];},
  'second matching frame':f=>{f.top.frames.push({...f.frame});},
  'binding revoked':f=>{f.endpoint.bound=()=>false;},
  'authority revoked':f=>{f.authority.current=()=>false;},
  'additional challenge':f=>{f.initial.challenge=true;},
  'insecure origin':f=>{f.frame.origin='http://passport.goofish.com';},
  'redirect':f=>f.childList[0].webContents.emit('will-redirect',{preventDefault:()=>{}}),
  'app quit':f=>f.electron.app.emit('before-quit')
})) test(mode + ' disarms the exact window',async t=>{
  const f=fixture(),host=f.setup();t.after(host.cancel);
  await f.start();change(f);f.scan();
  assert.ok(!f.events.includes('keep'));assert.equal(host.read().sdkLogin,false);
  assert.equal(f.childList[0].closed,true);
  assert.equal(f.events.filter(v=>v==='released').length,1);
});

test('no provider proof for this window: no controls or result', async t=>{
  const f=fixture();f.authority.claimWindow=()=>null;
  const host=f.setup();t.after(host.cancel);
  assert.equal((await f.start()).phase,'manual');
  f.scan();assert.deepEqual(f.events,['released']);
});

test('application close while consent is pending cannot open a late child',async()=>{
  const f=fixture();
  let reply;
  f.electron.dialog.showMessageBox=()=>new Promise(resolve=>{reply=resolve;});
  const host=f.setup(), opening=f.start();
  host.cancel();reply({response:1});await opening;
  assert.deepEqual(f.links,[]);assert.deepEqual(f.events,['released']);
});
