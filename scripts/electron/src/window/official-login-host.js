'use strict';

// Main process only. No IPC, preload, page script, storage or external-browser
// fallback. The account authority and native accessible control provider must
// be installed by the desktop host, never supplied by a renderer or URL.
const { randomUUID } = require('node:crypto');
const { performance } = require('node:perf_hooks');
const { bindOfficialWindow } = require('./official-window-binding');
const HOME = 'https://www.goofish.com';
const PASSPORT = 'https://passport.goofish.com';
const seen = new WeakSet();
const isHandle = value => value !== null && typeof value === 'object';
function accepts(value, origin) {
  try {
    const url = new URL(value);
    return url.origin === origin && !url.username && !url.password;
  } catch { return false; }
}

function makeOfficialLoginHost(electron, getParent, authority) {
  const { BrowserWindow, session, dialog } = electron;
  const enabled = !!authority && ['reserve', 'current', 'claimWindow', 'release']
    .every(k => typeof authority[k] === 'function');
  let active;
  let status = Object.freeze({ phase: enabled ? 'idle' : 'unavailable', action: 'none', sdkLogin: false });
  const read = () => status;
  const cancel = () => active?.stop('cancelled');

  async function open() {
    if (!enabled || active) return read();
    const parent = getParent();
    const owns = () => parent && getParent() === parent && !parent.isDestroyed();
    if (!owns() || !parent.isFocused()) return read();
    const task = {};
    active = task;
    let child, ticket, binding, connection, cutoff, timer;
    const current = () => active === task && owns() &&
      performance.now() < cutoff && authority.current(ticket, parent.id) === true;
    const stop = task.stop = phase => {
      if (active !== task) return read();
      active = undefined;
      clearTimeout(timer);
      parent.removeListener('closed', cancel);
      parent.webContents.removeListener('did-start-navigation', cancel);
      if (phase !== 'complete') {
        binding?.cancel();
        status = Object.freeze({ phase, action: status.action, sdkLogin: false });
      }
      try { connection?.dispose(); } catch { /* isolated cleanup */ }
      try { if (child && !child.isDestroyed()) child.destroy(); } catch { /* closed by owner */ }
      try { if (ticket) authority.release(ticket); } catch { /* never retry */ }
      return read();
    };
    status = Object.freeze({ phase: 'requesting', action: 'none', sdkLogin: false });
    try {
      ticket = authority.reserve(parent.id);
      if (!ticket || ![ticket.attempt, ticket.account, ticket.owner].every(isHandle) ||
          seen.has(ticket.attempt) || ticket.supportedRuntime !== true ||
          ticket.trustedDevice !== true) return stop('unbound');
      seen.add(ticket.attempt);
      cutoff = Math.min(ticket.deadline, performance.now() + 120000);
      if (!Number.isFinite(cutoff) || !current()) return stop('unbound');
      parent.once('closed', cancel);
      parent.webContents.on('did-start-navigation', cancel);
      timer = setTimeout(() => stop('expired'), cutoff - performance.now());
      const result = await dialog.showMessageBox(parent, {
        type: 'question', title: '闲鱼官方登录',
        message: '仅在本人可信设备上，允许本次登录选择“保持”吗？',
        detail: '请亲自扫码并确认。仅对本次专用窗口有效，无法保证登录时长。若验证或授权不匹配，将中止本次操作。',
        buttons: ['取消', '允许本次'], defaultId: 0, cancelId: 0, noLink: true
      });
      if (active !== task) return read();
      if (result.response !== 1 || !current() || !parent.isFocused()) return stop('cancelled');

      const isolated = session.fromPartition('official-login-' + randomUUID(), { cache: false });
      if (isolated === session.defaultSession || isolated.isPersistent()) return stop('unavailable');
      isolated.setPermissionRequestHandler((_, __, reply) => reply(false));
      isolated.setPermissionCheckHandler(() => false);
      isolated.on('will-download', e => e.preventDefault());
      child = new BrowserWindow({
        parent, modal: true, show: false, width: 960, height: 760, title: '闲鱼官方登录',
        webPreferences: {
          session: isolated, nodeIntegration: false, nodeIntegrationInSubFrames: false,
          contextIsolation: true, sandbox: true, webSecurity: true, webviewTag: false,
          devTools: false, allowRunningInsecureContent: false, navigateOnDragDrop: false,
          disableDialogs: true
        }
      });
      const wc = child.webContents;
      const fail = () => stop('manual');
      wc.setWindowOpenHandler(() => ({ action: 'deny' }));
      wc.on('will-attach-webview', e => e.preventDefault());
      child.on('page-title-updated', e => e.preventDefault());
      child.once('closed', () => stop('cancelled'));
      child.once('blur', fail);
      wc.once('render-process-gone', fail);
      wc.on('will-navigate', e => { e.preventDefault(); fail(); });
      wc.on('will-redirect', e => { e.preventDefault(); fail(); });
      wc.on('will-frame-navigate', e => {
        if (e.isMainFrame !== false || binding || !accepts(e.url, PASSPORT)) {
          e.preventDefault();
          fail();
        }
      });
      wc.on('did-start-navigation', () => { if (binding) fail(); });

      // WebFrameMain objects are document-bound. Do not trust frame indices,
      // an account number, a matching title, or a screen coordinate.
      function attach() {
        if (active !== task || binding || !child.isVisible() || !child.isFocused()) return;
        try {
          if (!current()) return fail();
          const top = wc.mainFrame;
          if (top.origin !== HOME || !accepts(top.url, HOME)) return fail();
          const candidates = top.frames.filter(f => f.origin === PASSPORT && accepts(f.url, PASSPORT));
          if (!candidates.length) return;
          if (candidates.length !== 1) return fail();
          const frame = candidates[0];
          const handles = Object.freeze({
            owner: ticket.owner, account: ticket.account, attempt: ticket.attempt,
            window: {}, tab: {}, document: {}, frame: {}, frameDocument: {}
          });
          const target = Object.freeze({
            parentId: parent.id, windowId: child.id, tabId: wc.id,
            topNode: top.frameTreeNodeId, loginNode: frame.frameTreeNodeId
          });
          if (![target.topNode, target.loginNode].every(Number.isInteger) ||
              target.topNode === target.loginNode) return fail();
          connection = authority.claimWindow(ticket, target);
          if (!connection || !['bound', 'prompt', 'pressKeepIfUnchanged', 'choiceReceipt',
            'sdkReceipt', 'onChange', 'dispose'].every(k => typeof connection[k] === 'function')) return fail();
          const same = () => current() && !child.isDestroyed() && child.isFocused() &&
            wc.mainFrame === top && top.origin === HOME && frame.origin === PASSPORT &&
            frame.parent === top && top.frames.filter(f => f.origin === PASSPORT).length === 1 &&
            top.frames.includes(frame) && connection.bound(ticket, target) === true;
          if (!same()) return fail();
          let consent = true;
          const port = {
            capture() {
              if (!same()) return null;
              const p = connection.prompt();
              if (!p) return null;
              return { ...handles, topOrigin: top.origin, loginOrigin: frame.origin,
                dedicated: true, focused: true, trustedDevice: true, boundToSdk: true, revoked: false,
                deadline: cutoff, challenge: p.challenge, phase: p.phase, userConfirmed: p.userConfirmed,
                dialog: p.dialog && { ...p.dialog, frameDocument: handles.frameDocument } };
            },
            takeOwnerConsent() {
              if (!consent || !same()) return null;
              consent = false;
              return { ...handles, keep: true };
            },
            pressKeepIfUnchanged(_, popup, button, limit) {
              if (!same()) return null;
              return connection.pressKeepIfUnchanged(ticket, target, popup, button, limit);
            },
            readConfirmation(_, receipt) {
              if (!same()) throw new Error('detached');
              const r = connection.choiceReceipt(ticket, target, receipt);
              if (!r) return null;
              if (r.receipt !== receipt || r.verified !== true) throw new Error('unconfirmed');
              return { ...handles, chosen: r.chosen, receipt, revoked: false };
            },
            readSdkConfirmation() {
              if (!same()) return null;
              const r = connection.sdkReceipt(ticket, target);
              return r && r.attempt === ticket.attempt && r.owner === ticket.owner &&
                r.account === ticket.account && r.verified === true && r.revoked === false
                ? { ...handles, verified: true, revoked: false } : null;
            }
          };
          binding = bindOfficialWindow(port);
          status = binding.read();
          if (status.phase !== 'armed') return fail();
          connection.onChange(() => {
            if (active !== task) return;
            const next = binding.advance();
            if (active !== task) return;
            status = next;
            if (!['armed', 'pending-confirmation', 'choice-confirmed'].includes(next.phase)) stop(next.phase);
          });
        } catch { fail(); }
      }
      wc.on('did-frame-finish-load', attach);
      child.on('focus', attach);
      status = Object.freeze({ phase: 'loading', action: 'none', sdkLogin: false });
      await child.loadURL(HOME + '/');
      if (active !== task || !current()) return stop('expired');
      child.show();
      attach();
      return read();
    } catch {
      return stop('unavailable');
    }
  }
  return Object.freeze({ enabled, open, read, cancel });
}

// Main-process native menu only. Production has no provider yet: do not show
// an actionable item, start a navigation or export privileged renderer APIs.
function installOfficialLogin(electron, getParent, authority) {
  const host = makeOfficialLoginHost(electron, getParent, authority);
  if (!host.enabled) return host;
  const menu = electron.Menu.getApplicationMenu();
  if (!menu) return host;
  const item = new electron.MenuItem({
    label: '闲鱼登录', submenu: [{
      label: '在专用窗口登录…',
      click: () => host.open()
    }]
  });
  menu.append(item);
  electron.Menu.setApplicationMenu(menu);
  electron.app.once('before-quit', host.cancel);
  return host;
}

module.exports = { installOfficialLogin };

