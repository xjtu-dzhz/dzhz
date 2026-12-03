import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { spawn } from "node:child_process";

const sourceFile = [
  new URL("../sports-run-ui.js", import.meta.url),
  new URL("../../../../plugin/sports-run-ui/sports-run-ui.js", import.meta.url),
].find(file => fs.existsSync(file));
assert.ok(sourceFile, "The local extension source exists");
const source = fs.readFileSync(sourceFile, "utf8");
const theme = { background: "#f5f5f5", foreground: "#111111", primary: "#247cff", dark: false };
const script = value => `(${source})(${JSON.stringify(value)})`;
const schoolUrl = "https://tyxylp.xjtu.edu.cn/bdlp_h5_fitness_test/view/h5xajt/";
const profile = fs.mkdtempSync(path.join(os.tmpdir(), "sports-controls-"));
const browser = spawn(process.env.BROWSER_PATH || "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe", [
  "--headless=new", "--disable-gpu", "--no-first-run", "--no-default-browser-check",
  "--remote-debugging-address=127.0.0.1", "--remote-debugging-port=0", `--user-data-dir=${profile}`, "about:blank",
], { windowsHide: true, stdio: "ignore" });
let socket;

// Synthetic school/Vue adapter. No school request, credentials, GPS or production map is used.
function setupSchool(options) {
  document.head.insertAdjacentHTML("beforeend", `<style>
    html,body{margin:0;font:16px sans-serif} uni-app,uni-page-body,uni-page-head{display:block}
    .runing{height:100vh}.runing-map{position:absolute;inset:44px 0 0;background:#b4d7c9}
    uni-map{display:block;height:100%}.runing-state{position:absolute;top:44px;left:10px;right:10px;padding:20px;background:white}
    .runing-handle{position:absolute;bottom:10px;left:10px;right:10px}
    .runing-handle__info{padding:16px}.runing-handle__btns{height:60px;position:relative;display:flex;align-items:center;justify-content:center}
    .runing-handle__btn{height:48px;width:180px;border:0;border-radius:24px;background:#247cff;color:white}
    .runing-handle__nav{position:absolute;right:10px;top:150px;padding:10px;background:white}
    .runing-handle__nav img{width:24px;height:24px}.runing-handle__nav.location{top:200px}.runing-modal-pass{position:absolute;top:230px;left:30px;right:30px;padding:20px;background:white;z-index:3}
    .modal_green{padding:12px;border:0}.runing-handle__tips{padding:12px}
  </style>`);
  document.body.innerHTML = `<uni-app><uni-page-head>学校导航</uni-page-head><uni-page-body>
    <button class="run__start-btn">开始乐跑</button><div class="runing">
    <div class="runing-map"><uni-map></uni-map></div>
    <div class="runing-state"><span class="runing-state__num">00:00:00</span></div>
    <div class="runing-handle">
      <div class="runing-handle__tips"><span>自由打卡，可自行安排顺序</span><button class="runing-handle__tips-icon">×</button></div>
      <div class="runing-handle__info">测试打卡点（距离 720 米）</div>
      <div class="runing-handle__btns"><button class="runing-handle__btns-icon original-locate">学校定位</button>
      <button class="runing-handle__btn runing-handle__btn--primary">开始乐跑</button>
      <button class="runing-handle__btns-icon original-refresh">学校刷新</button></div>
    </div>
    <button class="runing-handle__nav standards"><img src="icon-run-hegebiaozhun.png" alt="合格标准"></button>
    <button class="runing-handle__nav location"><img src="icon-run-dingwei.png" alt="定位"></button>
    <div class="runing-modal-pass u-model"><p class="rule-content">里程至少 2 公里，打卡 2 次</p><button class="modal-btn modal_green">我知道了</button></div>
    </div></uni-page-body></uni-app>`;
  window.audit = { frames: 0, intervals: 0, timers: new Map() };
  const raf = window.requestAnimationFrame.bind(window);
  window.requestAnimationFrame = callback => { audit.frames++; return raf(callback); };
  window.setInterval = () => { audit.intervals++; throw new Error("Persistent polling is forbidden"); };
  const timeout = window.setTimeout.bind(window), clear = window.clearTimeout.bind(window);
  window.setTimeout = (callback, delay) => {
    const id = timeout(() => { audit.timers.delete(id); callback(); }, delay);
    audit.timers.set(id, delay);
    return id;
  };
  window.clearTimeout = id => { audit.timers.delete(id); clear(id); };
  window.testHidden = false;
  Object.defineProperty(document, "hidden", { configurable: true, get: () => testHidden });
  window.schoolWatchers = new Set();
  const cache = new WeakMap();
  let queued = false;
  function flush() {
    queued = false;
    for (const watcher of [...schoolWatchers]) {
      const value = watcher.get();
      if (value !== watcher.value) { watcher.value = value; watcher.changed(value); }
    }
    const modal = document.querySelector(".runing-modal-pass"), tips = document.querySelector(".runing-handle__tips");
    if (modal && modal.style.display !== (vm.showPassSetting ? "" : "none"))
      modal.style.display = vm.showPassSetting ? "" : "none";
    if (tips && tips.style.display !== (vm.showTips ? "" : "none"))
      tips.style.display = vm.showTips ? "" : "none";
  }
  function reactive(value) {
    if (!value || typeof value !== "object") return value;
    if (cache.has(value)) return cache.get(value);
    const proxy = new Proxy(value, {
      get: (target, key) => reactive(target[key]),
      set(target, key, next) {
        target[key] = next;
        if (!queued) { queued = true; queueMicrotask(flush); }
        return true;
      },
    });
    cache.set(value, proxy);
    return proxy;
  }
  window.vm = reactive({
    isStart: false, runTime: 0, showPassSetting: true, showTips: true,
    point: { latitude: 34.25, longitude: 108.98 }, mapCtx: {},
  });
  vm.$watch = (get, changed) => {
    const watcher = { get, changed, value: get() };
    schoolWatchers.add(watcher);
    return () => schoolWatchers.delete(watcher);
  };
  window.store = reactive({ map: { mapInfo: { config: options.home ? null : {
    term_id: 4774, game_id: 18, token: "synthetic-secret-must-not-persist",
    time_rule_arr: [{ start_time: 21600, end_time: 28800, min_distance: 2 }, { start_time: 46800, end_time: 54000, min_distance: 2 }],
  } } } });
  document.querySelector("uni-app").__vue__ = { $store: { state: store } };
  window.getCurrentPages = () => [{ $vm: vm }];
  window.mapCalls = []; window.mapStatus = []; window.mapStyles = []; window.currentMapStyle = "amap://styles/custom";
  window.toasts = []; window.reLaunchCalls = [];
  window.originalClicks = 0; window.marker = 1;
  document.querySelector(".original-locate").onclick = () => originalClicks++;
  document.querySelector(".original-refresh").onclick = () => originalClicks++;
  document.querySelector(".modal_green").onclick = () => { vm.showPassSetting = false; };
  document.querySelector(".runing-handle__tips-icon").onclick = () => { vm.showTips = false; };
  window.mapComponent = { _map: options.noMap ? null : {
    getMapStyle: () => currentMapStyle,
    setMapStyle: value => { currentMapStyle = value; mapStyles.push(value); },
    setStatus: value => mapStatus.push(value),
    setZoomAndCenter: (...value) => mapCalls.push(value),
  } };
  document.querySelector("uni-map").__vue__ = mapComponent;
  window.uni = {
    showToast: value => toasts.push(value.title),
    reLaunch: value => { reLaunchCalls.push(value.url); location.hash = value.url; },
  };
  window.Date = class extends Date {
    getHours() { return 12; } getMinutes() { return 0; } getSeconds() { return 0; } getMilliseconds() { return 0; }
  };
  flush();
}

// School btnMap/showIconBtns branches, including uni-view long-press targets.
// Keep event handlers on these school nodes; the extension only arranges/styles them.
function renderSchoolStage(stage) {
  vm.btnState = String(stage);
  vm.isStart = stage > 1;
  vm.runTime = stage > 1 ? 2 : 0;
  const row = document.querySelector(".runing-handle__btns");
  const buttons = {
    0: [["SETTING", "开启位置", "primary"]],
    1: [["START", "开始乐跑", "primary"]],
    2: [["PAUSE", "长按暂停", "dark"]],
    3: [["STOP", "结束跑步", "dark"], ["RESTART", "继续跑步", "primary"]],
  }[stage];
  row.innerHTML = (stage === 1 ? '<uni-image class="runing-handle__btns-icon original-locate"></uni-image>' : "") +
    buttons.map(([key, label, type]) => `<uni-view class="runing-handle__btn runing-handle__btn--${type}" data-school-action="${key}">
      ${stage === 2 ? `<uni-view class="runing-handle__btn-label">${label}</uni-view>` : label}</uni-view>`).join("") +
    (stage === 1 ? '<uni-image class="runing-handle__btns-icon original-refresh"></uni-image>' : "");
  window.schoolActions ||= [];
  row.querySelectorAll("[data-school-action]").forEach(button => {
    button.onclick = () => schoolActions.push(button.dataset.schoolAction);
  });
  const hold = row.querySelector(".runing-handle__btn-label");
  if (hold) {
    hold.onclick = event => event.stopPropagation();
    hold.addEventListener("touchstart", event => { event.stopPropagation(); schoolActions.push("HOLD_START"); });
    hold.addEventListener("touchend", event => { event.stopPropagation(); schoolActions.push("HOLD_END"); });
  }
}

try {
  let port;
  for (let attempt = 0; attempt < 100; attempt++) {
    const file = path.join(profile, "DevToolsActivePort");
    if (fs.existsSync(file)) { port = Number(fs.readFileSync(file, "utf8").split("\n")[0]); break; }
    await new Promise(resolve => setTimeout(resolve, 100));
  }
  assert.ok(port, "Browser started");
  const targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
  socket = new WebSocket(targets.find(target => target.type === "page").webSocketDebuggerUrl);
  await new Promise((resolve, reject) => { socket.onopen = resolve; socket.onerror = reject; });
  let sequence = 0;
  const pending = new Map();
  const call = (method, params = {}) => new Promise((resolve, reject) => {
    const id = ++sequence;
    const timer = setTimeout(() => { pending.delete(id); reject(new Error(`Browser unresponsive: ${method}`)); }, 10_000);
    pending.set(id, { resolve, reject, timer });
    socket.send(JSON.stringify({ id, method, params }));
  });
  socket.onmessage = ({ data }) => {
    const message = JSON.parse(data);
    if (message.method === "Fetch.requestPaused") {
      const icon = message.params.request.url.includes("icon-run-");
      const content = icon
        ? '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="#6B7280" stroke-width="2"><rect x="4" y="3" width="16" height="18" rx="2"/><path d="M8 8h8M8 12h8M8 16h4"/></svg>'
        : '<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body><uni-page-body>School page</uni-page-body></body></html>';
      void call("Fetch.fulfillRequest", {
        requestId: message.params.requestId, responseCode: 200,
        responseHeaders: [{ name: "Content-Type", value: icon ? "image/svg+xml" : "text/html; charset=utf-8" }],
        body: Buffer.from(content).toString("base64"),
      });
      return;
    }
    const request = pending.get(message.id);
    if (!request) return;
    pending.delete(message.id); clearTimeout(request.timer);
    if (message.error) request.reject(new Error(message.error.message)); else request.resolve(message.result);
  };
  const evaluate = async expression => {
    const response = await call("Runtime.evaluate", { expression, returnByValue: true, awaitPromise: true });
    assert.equal(response.exceptionDetails, undefined, JSON.stringify(response.exceptionDetails));
    return response.result.value;
  };
  const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
  const until = async (expression, label, timeout = 3000) => {
    const end = Date.now() + timeout;
    while (Date.now() < end) { if (await evaluate(expression)) return; await wait(30); }
    assert.fail(label);
  };
  let caseId = 0;
  const fresh = async (options = {}) => {
    await call("Page.navigate", { url: `${schoolUrl}?fixture=${++caseId}#${options.home ? "/pages/run/index" : "/pages_run/runing"}` });
    await until(`location.search==='?fixture=${caseId}'&&!!document.querySelector('uni-page-body')`, "Fixture loaded");
    await evaluate(`(${setupSchool})(${JSON.stringify(options)})`);
  };
  const inject = async (value = theme) => { assert.equal(await evaluate(script(value)), true); await wait(80); };
  const active = () => until("document.documentElement.getAttribute('data-dzhz-run-ui')==='running'", "Compatible running page enhanced");
  const capture = async name => {
    if (!process.env.SPORTS_RUN_UI_REPORT_DIR) return;
    fs.mkdirSync(process.env.SPORTS_RUN_UI_REPORT_DIR, { recursive: true });
    const image = await call("Page.captureScreenshot", { format: "png" });
    fs.writeFileSync(path.join(process.env.SPORTS_RUN_UI_REPORT_DIR, `${name}.png`), Buffer.from(image.data, "base64"));
  };
  await call("Fetch.enable", { patterns: [{ urlPattern: "*", requestStage: "Request" }] });
  await call("Emulation.setDeviceMetricsOverride", { width: 390, height: 844, deviceScaleFactor: 1, mobile: true });

  await fresh({ home: true });
  assert.equal(await evaluate("!!document.querySelector('#dzhz-run-theme,.dzhz-run-control')"), false);
  await inject();
  assert.deepEqual(await evaluate("reLaunchCalls"), []);
  assert.notEqual(await evaluate("getComputedStyle(document.querySelector('uni-page-head')).display"), "none");
  assert.equal(await evaluate("currentMapStyle"), "amap://styles/custom", "The unconfigured home page retains the school map style");
  await evaluate("store.map.mapInfo.config={term_id:4774,game_id:18,time_rule_arr:[{start_time:21600,end_time:28800,min_distance:2},{start_time:46800,end_time:54000,min_distance:2}]}");
  await active();
  assert.equal(await evaluate("currentMapStyle"), "amap://styles/normal", "Light mode uses the native light map style");
  assert.deepEqual(await evaluate("reLaunchCalls"), ["/pages_run/runing"]);
  assert.equal(await evaluate("getComputedStyle(document.querySelector('.dzhz-run-locate')).backgroundColor"), "rgb(237, 241, 245)");
  assert.equal(await evaluate(`(()=>{
    const button=document.querySelector('.runing-handle__btn'),style=getComputedStyle(button),box=button.getBoundingClientRect();
    return style.display==='flex'&&style.alignItems==='center'&&style.justifyContent==='center'&&
      parseFloat(style.fontSize)>=16&&box.height===48;
  })()`), true, "The primary run button has a stable centered 48px layout");
  assert.equal(await evaluate(`(()=>{
    const button=document.querySelector('.modal-btn'),style=getComputedStyle(button),box=button.getBoundingClientRect();
    const range=document.createRange();range.selectNodeContents(button);const text=range.getBoundingClientRect();
    return style.display==='flex'&&style.alignItems==='center'&&style.justifyContent==='center'&&
      style.whiteSpace==='nowrap'&&parseFloat(style.fontSize)>=14&&box.height>=48&&
      Math.abs((text.left+text.right-box.left-box.right)/2)<1&&
      Math.abs((text.top+text.bottom-box.top-box.bottom)/2)<1;
  })()`), true, "The dialog button text is centered at a readable size");
  assert.equal(await evaluate(`(()=>{
    const boxes=['.dzhz-run-locate','.runing-handle__btn','.dzhz-run-refresh'].map(selector=>document.querySelector(selector).getBoundingClientRect());
    return boxes.every(box=>box.left>=0&&box.right<=innerWidth&&box.top>=0&&box.bottom<=innerHeight)&&
      boxes[0].right<=boxes[1].left&&boxes[1].right<=boxes[2].left;
  })()`), true, "Replacement controls fit the mobile viewport without overlap");
  await capture("plugin-lifecycle-light-synthetic");
  await inject({ ...theme, foreground: "#ECEEF2", dark: true });
  assert.deepEqual(await evaluate("reLaunchCalls"), ["/pages_run/runing"]);
  assert.equal(await evaluate("currentMapStyle"), "amap://styles/dark", "Dark mode uses the native map night style");
  assert.equal(await evaluate("getComputedStyle(document.querySelector('.dzhz-run-locate')).backgroundColor"), "rgb(48, 54, 64)");
  await capture("plugin-lifecycle-dark-synthetic");
  assert.ok(await evaluate("document.querySelector('#dzhz-window-hint').textContent.includes('06:00–08:00')"));
  assert.ok(await evaluate("document.querySelector('#dzhz-window-hint').textContent.includes('13:00–15:00')"));
  await evaluate("document.querySelector('.dzhz-run-locate').click()");
  assert.deepEqual(await evaluate("mapCalls"), [[17, [108.98, 34.25]]]);
  assert.equal(await evaluate("mapStatus[0].dragEnable&&mapStatus[0].touchZoom&&!mapStatus[0].doubleClickZoom"), true);
  assert.notEqual(await evaluate("getComputedStyle(document.querySelector('.standards')).display"), "none", "School rules entry remains accessible");
  const idleFrames = await evaluate("audit.frames");
  await wait(1100);
  assert.equal(await evaluate("audit.frames"), idleFrames, "A settled page has no periodic UI work");
  assert.equal(await evaluate("audit.intervals"), 0);
  assert.ok(await evaluate("[...audit.timers.values()].some(delay=>delay>=3599000&&delay<=3600100)"), "Time hints wake at the next scoring boundary");
  await evaluate("for(let i=0;i<100;i++)document.querySelector('.runing-state').appendChild(document.createElement('span'))");
  await wait(100);
  assert.ok((await evaluate("audit.frames")) - idleFrames <= 2, "Mutation bursts are coalesced");
  await evaluate("vm.isStart=true;document.querySelector('.dzhz-run-refresh').click()");
  await until("!document.querySelector('.dzhz-run-refresh')", "Active run loses refresh control");
  assert.equal(await evaluate("marker"), 1);
  assert.equal(await evaluate("document.querySelector('#dzhz-window-hint')"), null);
  await evaluate("document.querySelector('.original-refresh').click()");
  assert.equal(await evaluate("originalClicks"), 0, "Hidden original refresh is also guarded");
  await evaluate("vm.isStart=false;vm.runTime=20");
  await wait(80);
  assert.equal(await evaluate("!!document.querySelector('.dzhz-run-refresh')"), false);
  await evaluate("vm.runTime=0");
  await until("!!document.querySelector('.dzhz-run-refresh')", "Idle controls restore");

  await evaluate("document.querySelector('.modal_green').click()");
  await until("!vm.showPassSetting&&vm.showTips", "Dismissing rules leaves only the independent tip");
  await evaluate("document.querySelector('.runing-handle__tips-icon').click()");
  await until("!vm.showPassSetting&&!vm.showTips", "Dismissing the tip must not reopen rules");
  await wait(300);
  assert.equal(await evaluate("vm.showPassSetting||vm.showTips"), false, "Acknowledged reminders stay hidden");
  await until("document.documentElement.hasAttribute('data-dzhz-run-rules-acknowledged')", "Acknowledgment persisted");
  assert.equal(await evaluate("getComputedStyle(document.querySelector('.runing-modal-pass')).display"), "none");
  assert.equal(await evaluate("localStorage.getItem('dzhz.sports.run.reminders.v2').includes('synthetic-secret')"), false);
  await evaluate("vm.showPassSetting=true;vm.showTips=true");
  await until("!vm.showPassSetting&&!vm.showTips", "Remembered modals cannot leave an invisible overlay");
  await fresh();
  await inject(); await active();
  await until("!vm.showPassSetting&&!vm.showTips", "Same rules stay acknowledged after reentry");
  await evaluate("vm.isStart=true;store.map.mapInfo.config.time_rule_arr[0].min_distance=3");
  await wait(100);
  assert.equal(await evaluate("document.documentElement.hasAttribute('data-dzhz-run-rules-acknowledged')"), false);
  assert.equal(await evaluate("vm.showPassSetting"), false, "Changed rules never interrupt an active run");
  await evaluate("vm.isStart=false");
  await until("vm.showPassSetting", "Changed rules prompt when the run is idle");
  await evaluate("document.querySelector('.modal_green').click()");
  await until("!vm.showPassSetting", "Changed rules can be acknowledged");
  await evaluate("document.querySelector('.rule-content').textContent='里程至少 3 公里，打卡 3 次'");
  await until("vm.showPassSetting", "Rendered rule changes also invalidate acknowledgment");
  await evaluate("document.querySelector('.modal_green').click()");
  await until("!vm.showPassSetting", "New content acknowledged");
  await evaluate(`(()=>{
    const modal=document.querySelector('.runing-modal-pass'),next=modal.cloneNode(true);
    next.querySelector('.rule-content').textContent='里程至少 4 公里，打卡 4 次';
    next.querySelector('.modal_green').onclick=()=>{vm.showPassSetting=false;};
    modal.replaceWith(next);
  })()`);
  await until("vm.showPassSetting&&!document.documentElement.hasAttribute('data-dzhz-run-rules-acknowledged')",
    "Replacing the rule modal invalidates acknowledgment without changing VM or config");
  await evaluate("document.querySelector('.modal_green').click()");
  await until("!vm.showPassSetting", "Replacement rules can be acknowledged");
  await evaluate("document.querySelector('.rule-content').textContent='里程至少 5 公里，打卡 5 次'");
  await until("vm.showPassSetting", "The replacement modal remains observed");
  await evaluate("document.querySelector('.modal_green').click()");
  await until("!vm.showPassSetting", "Updated replacement content acknowledged");
  await evaluate("store.map.mapInfo.config.term_id=4775");
  await until("vm.showPassSetting", "A new term requires new acknowledgment");
  await evaluate("document.querySelector('.modal_green').click();document.querySelector('.standards').click()");
  await until("vm.showPassSetting&&!vm.showTips", "Existing standards entry restores only rules");
  assert.equal(await evaluate(`(()=>{
    const value=JSON.parse(localStorage.getItem('dzhz.sports.run.reminders.v2')||'{}');
    return !value.rules&&!!value.tips;
  })()`), true, "Opening rules must not clear the independent tip memory");

  await evaluate("testHidden=true;document.dispatchEvent(new Event('visibilitychange'))");
  const hiddenFrames = await evaluate("audit.frames");
  assert.equal(await evaluate("schoolWatchers.size"), 0);
  assert.equal(await evaluate("audit.timers.size"), 0, "All extension timers stop while hidden");
  await evaluate("vm.isStart=true;document.querySelector('.runing-state').appendChild(document.createElement('p'))");
  await wait(300);
  assert.equal(await evaluate("audit.frames"), hiddenFrames);
  await evaluate("testHidden=false;document.dispatchEvent(new Event('visibilitychange'))");
  await until("schoolWatchers.size===2&&!document.querySelector('.dzhz-run-refresh')", "Foreground resumes with current state");
  await inject({ ...theme, dark: true }); await inject(theme);
  assert.equal(await evaluate("schoolWatchers.size"), 2, "Theme changes cannot stack watchers");
  await evaluate("location.hash='/pages/run/rules'");
  await until("!document.documentElement.hasAttribute('data-dzhz-run-ui')", "Other routes restore the original UI");
  assert.notEqual(await evaluate("getComputedStyle(document.querySelector('uni-page-head')).display"), "none");
  assert.equal(await evaluate("document.querySelectorAll('.dzhz-run-control').length"), 0);
  assert.equal(await evaluate("schoolWatchers.size"), 0);
  assert.equal(await evaluate("audit.timers.size"), 0);
  await evaluate("location.hash='/pages_run/runing'");
  await active();
  await evaluate("document.querySelector('.runing-handle__btn').className='school-new-start'");
  await until("!document.documentElement.hasAttribute('data-dzhz-run-ui')", "Unknown school structure falls back");
  assert.notEqual(await evaluate("getComputedStyle(document.querySelector('.original-locate')).display"), "none");
  await evaluate("document.querySelector('.original-locate').click()");
  assert.equal(await evaluate("originalClicks"), 1, "Fallback preserves school handlers");

  // Recording regression: the school unmounts side icons after the countdown.
  // Running, paused and permission views must keep the same theme as idle.
  await fresh();
  await evaluate(`document.head.insertAdjacentHTML('beforeend', ${JSON.stringify(`<style>
    uni-view,uni-image,uni-cover-image{display:block}
    .runing-state{box-sizing:border-box;display:flex;justify-content:space-around;border-radius:5px}
    .runing-state__item{flex:1;text-align:center;min-width:0}
    .runing-state__num{font-size:28px;white-space:nowrap}
    .runing-state__label{font-size:12px}
    .runing-handle__info{background:#fff;padding:20px 14px;border-radius:5px}
    .runing-handle__btns{margin-top:20px;height:46px}
    .runing-handle__btn{margin:0 auto;width:146px;height:46px;line-height:46px;border-radius:23px;text-align:center}
    .runing-handle__btn--primary{background:#18c183;color:white}
    .runing-handle__btn--dark{background:#363d4d;color:white}
    .runing-handle__btn-label{height:46px;line-height:46px}
    .runing-handle__navs{position:absolute;right:0;top:0;transform:translateY(-110%)}
    .runing-handle__nav{position:relative;right:auto;top:auto;width:34px;height:34px;padding:0;margin-top:12px;background:#fff}
    .clock_icon_calc{width:34px;height:34px}
    .runing-handle__tips{display:flex;font-size:12px}
    .u-mode-center-box{position:fixed;top:30%;left:50%;transform:translateX(-50%);width:280px;background:white;z-index:9}
    .u-model{padding-top:24px;background:white}.u-model__title{text-align:center;font-weight:bold}
    .modal-container{padding:20px}.modal-content{font-size:14px;color:#666;line-height:23px}
    .modal-btns{margin:28px -10px 0;display:flex}
    .modal-btn{flex:1;margin:0 10px;line-height:35px;height:35px;border:1px solid #18c183}
    .modal-btn--default{color:#18c183}.modal-btn--primary{background:#18c183;color:white}
    .modal .u-model__footer{display:flex}
    .modal .u-model__footer .u-model__footer__button{min-width:100px;height:35px;border:1px solid #18c183;background:#18c183;color:#fff!important}
    .modal .u-model__footer .u-model__footer__button:nth-child(1){background:#fff;color:#18c183!important}
  </style>`)});
    document.querySelector('.run__start-btn').remove();
    document.querySelector('.runing-state').innerHTML='<uni-view class="runing-state__item"><uni-view class="runing-state__num">00′00″</uni-view><uni-view class="runing-state__label">平均配速</uni-view></uni-view><uni-view class="runing-state__item"><uni-view class="runing-state__num">00:00:02</uni-view><uni-view class="runing-state__label">用时</uni-view></uni-view><uni-view class="runing-state__item"><uni-view class="runing-state__num">00.0</uni-view><uni-view class="runing-state__label">公里数</uni-view></uni-view>';
    const info=document.querySelector('.runing-handle__info');
    info.innerHTML='<uni-view class="runing-handle__item"><uni-view class="runing-handle__item-label">测试打卡点（距你720米）</uni-view><uni-view class="runing-handle__item-pass">未打卡</uni-view></uni-view>';
    info.appendChild(document.querySelector('.runing-handle__btns'));
    const navs=document.createElement('uni-view');navs.className='runing-handle__navs';
    navs.innerHTML='<uni-view class="runing-handle__nav standards"><uni-cover-image class="clock_icon_calc" src="icon-run-hegebiaozhun.png"></uni-cover-image></uni-view><uni-view class="runing-handle__nav location"><uni-cover-image class="clock_icon_calc" src="icon-run-dingwei.png"></uni-cover-image></uni-view>';
    document.querySelectorAll('button.runing-handle__nav').forEach(el=>el.remove());
    document.querySelector('.runing-handle').appendChild(navs);
    document.querySelector('.runing-handle__tips').innerHTML='<uni-view class="runing-handle__tips-tag">自由打卡</uni-view><uni-view class="runing-handle__tips-txt">本跑区可自行安排顺序经过所有打卡点</uni-view><uni-view class="runing-handle__tips-icon">×</uni-view>';
    window.renderStage=${renderSchoolStage};
    vm.showPassSetting=false;
    renderStage(1);
  `);
  await inject(); await active();
  await evaluate(`window.themeLosses=0;window.stageObserver=new MutationObserver(records=>{
    themeLosses+=records.filter(record=>record.oldValue===null).length;
  });stageObserver.observe(document.documentElement,{attributes:true,attributeFilter:['data-dzhz-run-ui'],attributeOldValue:true});`);
  const controlsFit = `(()=>{
    const boxes=[...document.querySelectorAll('.runing-handle__btn,.dzhz-run-control')].map(el=>el.getBoundingClientRect()).sort((a,b)=>a.left-b.left);
    return boxes.every((box,i)=>box.width>=44&&box.height>=44&&box.left>=0&&box.right<=innerWidth&&box.top>=0&&box.bottom<=innerHeight&&(!i||boxes[i-1].right<=box.left));
  })()`;
  for (const width of [320, 390, 768]) {
    await call("Emulation.setDeviceMetricsOverride", { width, height: 844, deviceScaleFactor: 1, mobile: true });
    for (const dark of [true, false]) {
      await inject({ ...theme, foreground: dark ? "#ECEEF2" : theme.foreground, dark });
      for (const stage of [0, 1, 2, 3, 2, 1]) {
        await evaluate(`renderStage(${stage})`);
        await until(`document.documentElement.getAttribute('data-dzhz-run-ui')==='running'&&document.querySelector('.dzhz-run-locate')&&document.querySelector('.runing-handle__btns').getAttribute('data-dzhz-actions')==='${stage === 3 ? 2 : 1}'`, `Stage ${stage} stays enhanced`);
        assert.equal(await evaluate("getComputedStyle(document.querySelector('.runing-state')).backgroundColor"), dark ? "rgb(26, 29, 35)" : "rgb(255, 255, 255)");
        assert.equal(await evaluate("getComputedStyle(document.querySelector('uni-map')).filter"), "none", "The live map stays off the expensive full-screen filter path");
        assert.equal(await evaluate("mapComponent._map.getMapStyle()"), dark ? "amap://styles/dark" : "amap://styles/normal");
        assert.equal(await evaluate("!!document.querySelector('.dzhz-run-refresh')"), stage === 1);
        assert.equal(await evaluate(controlsFit), true, `Stage ${stage} fits ${width}px in ${dark ? "dark" : "light"}`);
        if (stage === 2) {
          await evaluate(`(()=>{const hold=document.querySelector('.runing-handle__btn-label');hold.dispatchEvent(new Event('touchstart',{bubbles:true}));hold.dispatchEvent(new Event('touchend',{bubbles:true}));})()`);
          assert.deepEqual(await evaluate("schoolActions.slice(-2)"), ["HOLD_START", "HOLD_END"], "School long-press handlers survive");
          assert.equal(await evaluate("getComputedStyle(document.querySelector('.runing-handle__btn')).backgroundColor"), dark ? "rgb(48, 54, 64)" : "rgb(237, 241, 245)");
        }
        if (stage === 3) {
          assert.equal(await evaluate(`(()=>{
            const buttons=[...document.querySelectorAll('.runing-handle__btn')];
            return buttons.length===2&&buttons.every(button=>{
              const style=getComputedStyle(button),box=button.getBoundingClientRect();
              return style.display==='flex'&&style.alignItems==='center'&&style.justifyContent==='center'&&
                parseFloat(style.fontSize)>=16&&box.height===48;
            });
          })()`), true, "Both paused-run actions use the same centered 48px layout");
          await evaluate("document.querySelector('[data-school-action=RESTART]').click()");
          assert.equal(await evaluate("schoolActions.at(-1)"), "RESTART");
          await evaluate(`document.body.insertAdjacentHTML('beforeend','<uni-view class="u-mode-center-box fixture-confirm"><uni-view class="u-model"><uni-view class="u-model__title">跑步提示</uni-view><uni-view class="modal-container"><uni-view class="modal-content">本次跑步距离过短，此次记录将不会保存</uni-view><uni-view class="modal-btns"><uni-view class="modal-btn modal-btn--default">结束跑步</uni-view><uni-view class="modal-btn modal-btn--primary">继续跑步</uni-view></uni-view></uni-view></uni-view></uni-view>')`);
          assert.equal(await evaluate("getComputedStyle(document.querySelector('.fixture-confirm .u-model')).backgroundColor"), dark ? "rgb(26, 29, 35)" : "rgb(255, 255, 255)");
          assert.equal(await evaluate("getComputedStyle(document.querySelector('.modal-btn--primary')).backgroundColor"), "rgb(36, 124, 255)");
          assert.equal(await evaluate(`(()=>{
            const button=document.querySelector('.fixture-confirm .modal-btn--primary'),style=getComputedStyle(button);
            return style.display==='flex'&&style.alignItems==='center'&&style.justifyContent==='center'&&parseFloat(style.fontSize)>=14;
          })()`), true, "Portaled finish buttons use the same centered typography");
          assert.equal(await evaluate(`(()=>{
            const boxes=[...document.querySelectorAll('.fixture-confirm .modal-btn')].map(el=>el.getBoundingClientRect());
            return boxes.every(box=>box.width>=44&&box.height>=44&&box.left>=0&&box.right<=innerWidth)&&boxes[0].right<=boxes[1].left;
          })()`), true, "Portaled finish controls fit");
          if (width === 390) await capture(`plugin-stages-${dark ? "dark" : "light"}-paused-synthetic`);
          await evaluate("document.querySelector('.fixture-confirm').remove()");
          await evaluate(`document.body.insertAdjacentHTML('beforeend','<uni-view class="u-mode-center-box fixture-confirm"><uni-view class="modal"><uni-view class="u-model"><uni-view class="u-model__footer"><uni-view class="u-model__footer__button">取消</uni-view><uni-view class="u-model__footer__button">确认</uni-view></uni-view></uni-view></uni-view></uni-view>')`);
          assert.equal(await evaluate("getComputedStyle(document.querySelector('.fixture-confirm .u-model__footer__button')).color"), dark ? "rgb(236, 238, 242)" : "rgb(53, 59, 70)", "School important green footer styles are overridden");
          assert.equal(await evaluate("getComputedStyle(document.querySelector('.fixture-confirm .u-model__footer__button:last-child')).backgroundColor"), "rgb(36, 124, 255)");
          assert.equal(await evaluate(`(()=>{
            const button=document.querySelector('.fixture-confirm .u-model__footer__button'),style=getComputedStyle(button);
            return style.display==='flex'&&style.alignItems==='center'&&style.justifyContent==='center'&&parseFloat(style.fontSize)>=14;
          })()`), true, "School footer buttons are centered too");
          await evaluate("document.querySelector('.fixture-confirm').remove()");
        }
        if (stage === 2 && width === 390) await capture(`plugin-stages-${dark ? "dark" : "light"}-running-synthetic`);
      }
      assert.equal(await evaluate("getComputedStyle(document.querySelector('.standards'),'::after').maskImage.startsWith('url(')"), true, "Standards uses a themed icon");
      assert.equal(await evaluate("getComputedStyle(document.querySelector('.runing-handle__tips-icon'),'::after').maskImage.startsWith('url(')"), true, "Dismiss uses a themed icon");
      assert.equal(await evaluate("document.querySelector('.standards').getAttribute('aria-label')"), "合格标准");
    }
  }
  assert.equal(await evaluate("themeLosses"), 0, "State transitions never remove/reapply the theme");
  await evaluate("stageObserver.disconnect()");
  await evaluate("document.querySelector('.standards').dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',bubbles:true}))");
  await until("vm.showPassSetting&&!vm.showTips", "School standards entry works from keyboard without restoring tips");
  await evaluate("vm.btnState='unknown'");
  await until("!document.documentElement.hasAttribute('data-dzhz-run-ui')", "Unknown school stage still falls back");
  assert.equal(await evaluate("document.querySelector('.standards').hasAttribute('data-dzhz-icon')||document.querySelector('.standards').hasAttribute('aria-label')"), false, "Fallback removes only plugin accessibility/icon attributes");
  await call("Emulation.setDeviceMetricsOverride", { width: 390, height: 844, deviceScaleFactor: 1, mobile: true });

  await fresh({ noMap: true }); await inject(); await active();
  await evaluate("document.querySelector('.dzhz-run-locate').click()");
  assert.equal(await evaluate("document.querySelector('.dzhz-run-locate').getAttribute('aria-busy')"), "true");
  await wait(250);
  await evaluate("mapComponent._map={setZoomAndCenter:(...args)=>mapCalls.push(args)}");
  await until("mapCalls.length===1", "A delayed map completes the queued location request");
  assert.deepEqual(await evaluate("mapCalls[0]"), [17, [108.98, 34.25]]);
  assert.equal(await evaluate("document.querySelector('.dzhz-run-locate').disabled"), false);
  await evaluate("vm.point={latitude:null,longitude:null};document.querySelector('.dzhz-run-locate').click()");
  await wait(250);
  await evaluate("vm.point={latitude:34.26,longitude:108.99}");
  await until("mapCalls.length===2", "A delayed location fix completes the request");
  await evaluate("mapComponent._map={setZoom:value=>mapCalls.push(['zoom',value]),setCenter:value=>mapCalls.push(['center',value])};document.querySelector('.dzhz-run-locate').click()");
  assert.deepEqual(await evaluate("mapCalls.slice(-2)"), [["zoom", 17], ["center", [108.99, 34.26]]]);
  await evaluate("mapComponent._map={setZoom:value=>mapCalls.push(['zoom',value])};vm.mapCtx.moveToLocation=value=>mapCalls.push(['move',value.latitude,value.longitude]);document.querySelector('.dzhz-run-locate').click()");
  assert.deepEqual(await evaluate("mapCalls.slice(-2)"), [["zoom", 17], ["move", 34.26, 108.99]]);
  await evaluate("mapComponent._map={setZoomAndCenter:()=>{throw new Error('synthetic SDK failure')}};document.querySelector('.dzhz-run-locate').click()");
  await until("!document.documentElement.hasAttribute('data-dzhz-run-ui')", "SDK exceptions restore school controls");
  assert.ok(await evaluate("toasts.some(value=>value.includes('地图暂不可用'))"));
  assert.notEqual(await evaluate("getComputedStyle(document.querySelector('.original-locate')).display"), "none");

  await fresh(); await inject(); await active();
  await evaluate("mapComponent._map={setZoom:()=>{}};document.querySelector('.runing-state').appendChild(document.createElement('p'))");
  await until("!document.documentElement.hasAttribute('data-dzhz-run-ui')", "A map without centering support preserves original controls");
  assert.notEqual(await evaluate("getComputedStyle(document.querySelector('.original-refresh')).display"), "none");
  await evaluate("document.querySelector('.original-refresh').click()");
  assert.equal(await evaluate("originalClicks"), 1);

  await fresh(); await inject(); await active();
  await evaluate("mapComponent._map={setZoom:()=>{}};vm.mapCtx.moveToLocation=options=>{window.lateFailure=options.fail};document.querySelector('.dzhz-run-locate').click();location.hash='/pages/run/rules'");
  await until("!document.documentElement.hasAttribute('data-dzhz-run-ui')", "Leave while the school camera callback is pending");
  await evaluate("location.hash='/pages_run/runing'");
  await active();
  await evaluate("lateFailure()");
  assert.equal(await evaluate("document.documentElement.getAttribute('data-dzhz-run-ui')"), "running", "Late camera failures cannot tear down a later visit");
  assert.deepEqual(await evaluate("toasts"), []);

  await evaluate("mapComponent._map={setZoom:()=>{}};window.locateFailures=[];vm.mapCtx.moveToLocation=options=>locateFailures.push(options.fail);document.querySelector('.dzhz-run-locate').click();document.querySelector('.dzhz-run-locate').click()");
  assert.equal(await evaluate("locateFailures.length"), 2);
  await evaluate("locateFailures[0]()");
  assert.equal(await evaluate("document.documentElement.getAttribute('data-dzhz-run-ui')"), "running", "A stale camera failure cannot tear down a newer request");
  assert.deepEqual(await evaluate("toasts"), []);
  await evaluate("locateFailures[1]()");
  await until("!document.documentElement.hasAttribute('data-dzhz-run-ui')", "The current camera failure still restores school controls");
  assert.ok(await evaluate("toasts.some(value=>value.includes('定位未完成'))"));

  await fresh({ noMap: true }); await inject(); await active();
  await evaluate("document.querySelector('.dzhz-run-locate').click()");
  await until("toasts.length>0", "A missing SDK receives bounded failure feedback", 5000);
  assert.ok(await evaluate("toasts[0].includes('地图尚未就绪')"));
  assert.equal(await evaluate("document.querySelector('.dzhz-run-locate').disabled"), false);

  await fresh();
  await evaluate("localStorage.removeItem('dzhz.sports.run.reminders.v2');localStorage.setItem('dzhz.sports.run.rules-acknowledged.v1','1')");
  await inject(); await active();
  assert.equal(await evaluate("vm.showPassSetting"), true, "Legacy blanket opt-outs do not acknowledge unknown current rules");
  await evaluate("document.querySelector('.modal_green').click()");
  await until("!vm.showPassSetting", "Current rules acknowledged");
  await evaluate("document.querySelector('.runing-modal-pass').remove();store.map.mapInfo.config.term_id=5000");
  await until("vm.showPassSetting", "New-term rules request a modal even when the old modal was unmounted");
  await evaluate("document.body.insertAdjacentHTML('beforeend','<div class=\"runing-modal-pass\"><p>本学期至少 3 公里</p><button class=\"modal_green\">我知道了</button></div>')");
  await wait(80);
  await evaluate("document.querySelector('.modal_green').click()");
  await until("document.documentElement.hasAttribute('data-dzhz-run-rules-acknowledged')", "Portaled school modals remain supported");

  await fresh();
  await evaluate("Storage.prototype.getItem=()=>{throw new Error('synthetic storage unavailable')};Storage.prototype.setItem=()=>{throw new Error('synthetic storage unavailable')};Storage.prototype.removeItem=()=>{throw new Error('synthetic storage unavailable')}");
  await inject(); await active();
  await evaluate("document.querySelector('.modal_green').click()");
  await until("document.documentElement.hasAttribute('data-dzhz-run-rules-acknowledged')", "Unavailable storage still supports current-document acknowledgment");
  await evaluate("document.querySelector('.standards').click()");
  await until("vm.showPassSetting&&!vm.showTips&&!document.documentElement.hasAttribute('data-dzhz-run-rules-acknowledged')", "Unavailable storage does not block restoring only rules");

  await fresh({ home: true });
  await evaluate("store.map.mapInfo.config={term_id:5000};uni.reLaunch=value=>{reLaunchCalls.push(value.url);value.fail()}");
  await inject();
  await wait(1000);
  assert.equal(await evaluate("reLaunchCalls.length"), 3, "Failed school navigation retries are bounded");
  assert.equal(await evaluate("audit.timers.size"), 0);
  assert.equal(await evaluate("document.documentElement.hasAttribute('data-dzhz-run-ui')"), false);

  await fresh(); await inject(); await active();
  await evaluate("vm.point={latitude:999,longitude:108.98};document.querySelector('.dzhz-run-locate').click()");
  await until("toasts.length>0", "Invalid coordinates receive bounded failure feedback", 5000);
  assert.ok(await evaluate("toasts[0].includes('有效位置')"));
  assert.equal(await evaluate("mapCalls.length"), 0);
  assert.equal(await evaluate("document.querySelector('.dzhz-run-locate').disabled"), false);
  await evaluate("window.__dzhzRunUi.destroy()");
  assert.equal(await evaluate("document.querySelectorAll('#dzhz-run-theme,.dzhz-run-control').length"), 0);
  assert.equal(await evaluate("mapComponent._map.getMapStyle()"), "amap://styles/custom", "Disabling the extension restores the school map style");
  assert.equal(await evaluate("schoolWatchers.size"), 0);
  assert.equal(await evaluate("audit.timers.size"), 0);
  await fresh();
  assert.equal(await evaluate("!!document.querySelector('#dzhz-run-theme,.dzhz-run-control')"), false, "Disabled extension never changes the page");
  assert.notEqual(await evaluate("getComputedStyle(document.querySelector('.runing-modal-pass')).display"), "none");
  console.log("PASS: school permission/idle/running/paused controls and finish dialogs, both themes at 320/390/768px; fallback, location, lifecycle and reminder protections.");
  await call("Browser.close");
} finally {
  socket?.close();
  browser.kill();
  // Keep the isolated temporary profile until the browser exits.
}
