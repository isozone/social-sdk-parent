'use strict';

// Local fixture only: parse fixed labels into isolated, in-process UI controls.
// No real website, login, browser, personal data or remote channel is used.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { createRequire } = require('node:module');
const { resolve } = require('node:path');
const web = createRequire(resolve(__dirname, '../../../social-sdk-xianyu-manager-web/package.json'));
const { parse } = web('@vue/compiler-dom');
const { bindOfficialWindow } = require('../src/window/official-window-binding');

function fixture() {
  const root = parse('<section role="dialog"><h2>保持登录状态</h2><button>不保持 （7秒后自动选择）</button><button>保持</button></section>').children[0];
  const [title, ...buttons] = root.children;
  const clicks = [];
  const frameDocument = {};
  const popup = {
    handle: {}, frameDocument, visible: true, title: title.children[0].content,
    buttons: buttons.map(node => {
      const handle = new EventTarget();
      const name = node.children[0].content;
      handle.addEventListener('click', () => clicks.push(name));
      return { role: node.tag, name, handle, visible: true, enabled: true };
    })
  };
  const snapshot = {
    topOrigin: 'https://www.goofish.com', loginOrigin: 'https://passport.goofish.com',
    window: {}, tab: {}, document: {}, frame: {}, frameDocument,
    attempt: {}, owner: {}, account: {}, dedicated: true, trustedDevice: true,
    boundToSdk: true, focused: true, challenge: false, revoked: false,
    phase: 'scanned', userConfirmed: true, deadline: 100, dialog: popup
  };
  let now = 1;
  const receipt = {};
  const port = {
    capture: () => snapshot,
    takeOwnerConsent: binding => ({...binding, keep: true}),
    pressKeepIfUnchanged(binding, dialogHandle, buttonHandle, cutoff) {
      if (Object.keys(binding).some(key => snapshot[key] !== binding[key]) ||
          snapshot.dialog?.handle !== dialogHandle || now >= cutoff || snapshot.revoked ||
          snapshot.challenge || !snapshot.dialog.buttons.some(b => b.handle === buttonHandle && b.name === '保持' && b.role === 'button' && b.enabled && b.visible)) return null;
      buttonHandle.dispatchEvent(new Event('click'));
      return receipt;
    },
    readConfirmation: () => null
  };
  function bind() {
    // Host decision is taken before the phone is scanned, even for tests that
    // immediately present a post-scan state at the first update.
    const saved = {phase:snapshot.phase, userConfirmed:snapshot.userConfirmed, dialog:snapshot.dialog};
    Object.assign(snapshot, {phase:'waiting-for-scan', userConfirmed:false, dialog:null});
    try { return bindOfficialWindow(port, () => now); }
    finally { Object.assign(snapshot, saved); }
  }
  return { clicks, snapshot, port, receipt, move: n => {now = n;}, bind };
}

test('no adapter: unavailable; an SDK account number is not a binding', () => {
  assert.equal(bindOfficialWindow().advance().phase, 'unavailable');
  const f = fixture();
  f.snapshot.account = 42;
  assert.equal(f.bind().advance().phase, 'unbound');
  assert.deepEqual(f.clicks, []);
});

test('declined or unrelated opt-in cannot select a button', () => {
  for (const override of [{keep:false}, {account:{}}, {owner:{}}, {attempt:{}}]) {
    const f = fixture();
    f.port.takeOwnerConsent = binding => ({...binding, keep:true, ...override});
    assert.equal(f.bind().advance().phase, 'manual');
    assert.deepEqual(f.clicks, []);
  }
});

test('scan → single positive choice → separate browser and SDK evidence', () => {
  const f = fixture();
  const popup = f.snapshot.dialog;
  Object.assign(f.snapshot, {phase:'waiting-for-scan', dialog:null, userConfirmed:false});
  const flow = f.bind();
  assert.equal(flow.advance().phase, 'armed');
  assert.deepEqual(f.clicks, []);
  Object.assign(f.snapshot, {phase:'scanned', dialog:popup, userConfirmed:true});
  assert.equal(flow.advance().action, 'attempted');
  f.snapshot.dialog = null;
  assert.equal(flow.advance().action, 'attempted');
  f.port.readConfirmation = binding => ({...binding, receipt:f.receipt, chosen:'保持', revoked:false, sdkAccepted:true});
  assert.deepEqual(flow.advance(), {phase:'choice-confirmed', action:'confirmed', sdkLogin:false});
  f.port.readSdkConfirmation = binding => ({...binding, account:{}, verified:true, revoked:false});
  assert.equal(flow.advance().sdkLogin, false);
  f.port.readSdkConfirmation = binding => ({...binding, verified:true, revoked:false});
  assert.equal(flow.advance().sdkLogin, true);
  assert.equal(flow.advance().phase, 'complete');
  assert.deepEqual(f.clicks, ['保持']);
});

for (const [reason, mismatch] of Object.entries({
  'not bound': {boundToSdk:false}, 'untrusted device':{trustedDevice:false},
  'new tab':{tab:{}}, 'new window':{window:{}}, 'new document':{document:{}},
  'iframe changed':{frame:{}}, 'iframe navigated':{frameDocument:{}}, 'new account':{account:{}},
  'wrong owner':{owner:{}}, 'superseded login':{attempt:{}}, 'other site':{topOrigin:'https://www.goofish.com.invalid'},
  'non-HTTPS':{loginOrigin:'http://passport.goofish.com'}, 'wrong site':{loginOrigin:'https://example.invalid'},
  'no mobile confirmation':{userConfirmed:false}, 'challenge':{challenge:true}, 'background':{focused:false},
  'revoked':{revoked:true}, 'shared window':{dedicated:false}, 'deadline shortened':{deadline:1}
})) test(reason + ': no dispatch', () => {
  const f = fixture(), flow = f.bind();
  Object.assign(f.snapshot, mismatch);
  flow.advance(); flow.advance();
  assert.deepEqual(f.clicks, []);
});

test('wrong title, hidden, duplicate or non-button controls', () => {
  for (const mutate of [
    d => d.title = '确认登录', d => d.visible = false, d => d.frameDocument = {},
    d => d.buttons[1].name = '不保持', d => d.buttons[1].enabled = false,
    d => d.buttons[1].name = ' 保持', d => d.buttons[1].role = 'link',
    d => d.buttons.push({...d.buttons[1]})
  ]) {
    const f = fixture();
    mutate(f.snapshot.dialog);
    f.bind().advance();
    assert.deepEqual(f.clicks, []);
  }
});

test('cancel, expiry, superseding and replay cannot revive an approval', () => {
  for (const change of [
    (f, flow) => flow.cancel(), f => f.move(100), f => f.move(0), f => {
      const next = fixture();
      next.snapshot.owner = f.snapshot.owner;
      next.bind();
    }
  ]) {
    const f = fixture(), flow = f.bind();
    change(f, flow);
    flow.advance();
    assert.equal(f.bind().advance().phase, 'replayed');
    assert.deepEqual(f.clicks, []);
  }
});

test('a late transition at time of activation is rejected by the scoped adapter', () => {
  const f = fixture(), original = f.port.pressKeepIfUnchanged;
  f.port.pressKeepIfUnchanged = (...args) => {
    f.snapshot.document = {};
    return original(...args);
  };
  const flow = f.bind();
  assert.equal(flow.advance().phase, 'unconfirmed');
  flow.advance();
  assert.deepEqual(f.clicks, []);
});

test('ambiguous acknowledgement and reentrant activation never cause a retry', () => {
  const f = fixture(), flow = f.bind();
  f.snapshot.dialog.buttons[1].handle.addEventListener('click', () => flow.advance());
  f.port.readConfirmation = binding => ({...binding, receipt:{}, chosen:'保持', revoked:false});
  flow.advance();
  assert.equal(flow.advance().phase, 'unconfirmed');
  assert.equal(flow.advance().sdkLogin, false);
  assert.deepEqual(f.clicks, ['保持']);
});

test('order is not identity: even when swapped only the positive control receives an event', () => {
  const f = fixture();
  f.snapshot.dialog.buttons.reverse();
  f.bind().advance();
  assert.deepEqual(f.clicks, ['保持']);
});

test('an adapter cannot manufacture consent after the prompt appears', () => {
  const f = fixture();
  assert.equal(bindOfficialWindow(f.port, () => 1).advance().phase, 'manual');
  assert.deepEqual(f.clicks, []);
});

test('a throwing adapter cannot repeat an already delivered click', () => {
  const f = fixture(), press = f.port.pressKeepIfUnchanged;
  f.port.pressKeepIfUnchanged = (...args) => {
    press(...args);
    throw new Error('fixture acknowledgement unavailable');
  };
  const flow = f.bind();
  assert.equal(flow.advance().phase, 'unconfirmed');
  assert.equal(flow.advance().sdkLogin, false);
  assert.deepEqual(f.clicks, ['保持']);
});
