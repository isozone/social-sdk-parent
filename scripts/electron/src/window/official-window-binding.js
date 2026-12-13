'use strict';

// Main-process boundary only. No renderer IPC, browser automation, page scripts,
// storage or network. An actual host must provide a trusted, scoped adapter;
// there is deliberately no default path from accountId / QR data / window URL.
const { performance } = require('node:perf_hooks');

const used = new WeakSet();
const live = new WeakMap();
const ownerAttempt = new WeakMap();
const references = ['attempt', 'owner', 'account', 'window', 'tab', 'document', 'frame', 'frameDocument'];
const opaque = value => value !== null && typeof value === 'object';
const matches = (a, b) => !!b && references.every(key => a[key] === b[key]);
const allowed = b => b?.topOrigin === 'https://www.goofish.com' &&
  b.loginOrigin === 'https://passport.goofish.com' &&
  b.dedicated === true && b.focused === true && b.trustedDevice === true &&
  b.boundToSdk === true && b.revoked === false && b.challenge === false;

const viewState = (phase, action = 'none', sdkLogin = false) =>
  Object.freeze({ phase, action, sdkLogin });

function halted(reason) {
  const read = () => viewState(reason);
  return Object.freeze({ read, advance: read, cancel: read });
}

// capture() returns main-owned opaque handles, never QR data, addresses, user
// identifiers, page contents, cookies or account tokens. A deadline must use
// performance.now() units; a local cap shortens consent, not platform lifetime.
// The adapter must atomically compare the exact snapshot at action time.
function bindOfficialWindow(port, now = () => performance.now()) {
  if (!port) return halted('unavailable');
  let binding, deadline, lastClock;
  try {
    const b = port.capture();
    if (!allowed(b) || !references.every(key => opaque(b[key]))) return halted('unbound');
    if (used.has(b.attempt)) return halted('replayed');
    if (b.phase !== 'waiting-for-scan' || b.dialog != null || b.userConfirmed !== false) return halted('manual');
    const clock = now();
    if (!Number.isFinite(clock) || !Number.isFinite(b.deadline) || b.deadline <= clock) return halted('expired');
    lastClock = clock;
    used.add(b.attempt);
    binding = Object.freeze(Object.fromEntries(references.map(k => [k, b[k]])));
    live.set(binding.window, binding.attempt);
    ownerAttempt.set(binding.owner, binding.attempt);
    deadline = Math.min(clock + 120000, b.deadline);
    // This decision must originate from a trusted, single-use host control.
    const consent = port.takeOwnerConsent(binding);
    if (!matches(binding, consent) || consent.keep !== true) return halted('manual');
  } catch {
    return halted('unavailable');
  }

  let state = viewState('armed'), closed = false, busy = false, receipt;
  const stop = reason => {
    if (!closed) {
      closed = true;
      state = viewState(reason, state.action, state.sdkLogin);
      if (live.get(binding.window) === binding.attempt) live.delete(binding.window);
      if (ownerAttempt.get(binding.owner) === binding.attempt) ownerAttempt.delete(binding.owner);
    }
    return state;
  };
  const expired = () => {
    const clock = now();
    if (!Number.isFinite(clock) || clock < lastClock || clock >= deadline) return true;
    lastClock = clock;
    return false;
  };
  const current = () => live.get(binding.window) === binding.attempt &&
    ownerAttempt.get(binding.owner) === binding.attempt;
  function advance() {
    if (closed || busy) return state;
    busy = true;
    try {
      if (!current() || expired()) return stop('expired');
      if (state.action !== 'none') {
        // A vanished dialog or restored homepage is not a receipt.
        const evidence = port.readConfirmation(binding, receipt);
        if (closed || !current() || expired()) return stop('expired');
        if (evidence == null) return state;
        if (!matches(binding, evidence) || evidence.receipt !== receipt ||
            evidence.revoked !== false) return stop('unconfirmed');
        if (evidence.chosen !== '保持') return stop('unconfirmed');
        state = viewState('choice-confirmed', 'confirmed');
        const grant = port.readSdkConfirmation?.(binding);
        if (closed || !current() || expired()) return stop('expired');
        if (matches(binding, grant) && grant.verified === true && grant.revoked === false) {
          state = viewState('complete', 'confirmed', true);
          return stop('complete');
        }
        return state;
      }
      const p = port.capture();
      if (!matches(binding, p) || !allowed(p)) return stop('manual');
      if (!Number.isFinite(p.deadline)) return stop('manual');
      deadline = Math.min(deadline, p.deadline);
      if (expired()) return stop('expired');
      if (p.phase === 'waiting-for-scan' && p.dialog == null) return state;
      const d = p.dialog;
      if (p.phase !== 'scanned' || p.userConfirmed !== true ||
          !d || d.visible !== true || !opaque(d.handle) ||
          d.title !== '保持登录状态' || d.frameDocument !== binding.frameDocument ||
          !Array.isArray(d.buttons) || d.buttons.length !== 2) return stop('manual');
      const keep = d.buttons.find(x => x.name === '保持');
      const refuse = d.buttons.find(x => /^不保持(?:\s*[（(]\d+秒后自动选择[）)])?$/u.test(x.name));
      if (!keep || !refuse || keep.handle === refuse.handle ||
          !d.buttons.every(x => x.role === 'button' && x.visible === true &&
            x.enabled === true && opaque(x.handle))) return stop('manual');
      if (closed || expired() || !current()) return stop('expired');
      // Consume before dispatch: even an exception after delivery cannot retry.
      state = viewState('pending-confirmation', 'attempted');
      receipt = port.pressKeepIfUnchanged(binding, d.handle, keep.handle, deadline);
      if (closed || !current() || !opaque(receipt)) return stop('unconfirmed');
      return state;
    } catch {
      return stop(state.action === 'none' ? 'manual' : 'unconfirmed');
    } finally {
      busy = false;
    }
  }

  return Object.freeze({ read: () => state, advance, cancel: () => stop('cancelled') });
}

module.exports = { bindOfficialWindow };
