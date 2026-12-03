import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { spawn } from "node:child_process";

// Run with node; BROWSER_PATH can point to a local Chromium/Chrome/Edge executable.
const source = fs.readFileSync(new URL("../../../../plugin/sports-run-ui/sports-run-ui.js", import.meta.url), "utf8");
const theme = { background: "#f5f5f5", foreground: "#111111", primary: "#247cff", dark: false };
const controls = `(${source})(${JSON.stringify(theme)})`;
const schoolUrl = "https://tyxylp.xjtu.edu.cn/bdlp_h5_fitness_test/view/h5xajt/#/pages/run/index";
const profile = fs.mkdtempSync(path.join(os.tmpdir(), "sports-controls-"));
const browser = spawn(process.env.BROWSER_PATH || "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe", [
  "--headless=new", "--disable-gpu", "--no-first-run", "--no-default-browser-check",
  "--remote-debugging-address=127.0.0.1", "--remote-debugging-port=0", `--user-data-dir=${profile}`, "about:blank",
], { windowsHide: true, stdio: "ignore" });
let socket;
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
  socket.onmessage = ({ data }) => {
    const message = JSON.parse(data);
    if (message.method === "Fetch.requestPaused") {
      // Fulfill locally before network access. No school requests or credentials are used.
      void call("Fetch.fulfillRequest", {
        requestId: message.params.requestId, responseCode: 200,
        responseHeaders: [{ name: "Content-Type", value: "text/html; charset=utf-8" }],
        body: Buffer.from("<!doctype html><html><head></head><body><uni-page-body><p>School page</p></uni-page-body></body></html>").toString("base64"),
      });
      return;
    }
    const request = pending.get(message.id);
    if (!request) return;
    pending.delete(message.id);
    clearTimeout(request.timeout);
    if (message.error) request.reject(new Error(message.error.message));
    else request.resolve(message.result);
  };
  const call = (method, params = {}) => new Promise((resolve, reject) => {
    const id = ++sequence;
    const timeout = setTimeout(() => reject(new Error(`Browser unresponsive: ${method}`)), 5000);
    pending.set(id, { resolve, reject, timeout });
    socket.send(JSON.stringify({ id, method, params }));
  });
  const evaluate = async expression => {
    const response = await call("Runtime.evaluate", { expression, returnByValue: true, awaitPromise: true });
    assert.equal(response.exceptionDetails, undefined, JSON.stringify(response.exceptionDetails));
    return response.result.value;
  };
  await call("Fetch.enable", { patterns: [{ urlPattern: "*", requestStage: "Request" }] });
  await call("Page.navigate", { url: schoolUrl });
  for (let attempt = 0; attempt < 50; attempt++) {
    if (await evaluate("location.href") === schoolUrl) break;
    await new Promise(resolve => setTimeout(resolve, 50));
  }
  assert.equal(await evaluate("location.href"), schoolUrl);
  await evaluate(`document.body.innerHTML='<uni-app></uni-app><button class="run__start-btn">开始乐跑</button><div class="runing-handle"><div class="runing-handle__info"></div><div class="runing-handle__btns"><i class="runing-handle__btns-icon"></i><i class="runing-handle__btns-icon"></i></div></div><div class="runing-map"><uni-map></uni-map></div>';
    window.vm={isStart:false,runTime:0,point:{latitude:34.25,longitude:108.98},mapCtx:{}};
    window.getCurrentPages=()=>[{$vm:vm}];
    document.querySelector('uni-app').__vue__={$store:{state:{map:{mapInfo:{}}}}};
    window.reLaunchCalls=[];window.uni={reLaunch:options=>reLaunchCalls.push(options.url)};
    window.mapCalls=[];window.mapStatus=[];
    document.querySelector('uni-map').__vue__={_map:{setStatus:v=>mapStatus.push(v),setZoomAndCenter:(...v)=>mapCalls.push(v)}};
    window.Date=class extends Date {getHours(){return 12}getMinutes(){return 0}getSeconds(){return 0}};
    window.marker=1;
  `);
  assert.equal(await evaluate("!!document.querySelector('#dzhz-run-theme,.dzhz-run-control')"), false, "Default page stays original");
  await evaluate(controls);
  assert.deepEqual(await evaluate("reLaunchCalls"), [], "Wait for authentication and school configuration before navigating");
  await evaluate(`document.querySelector('uni-app').__vue__.$store.state.map.mapInfo.config={time_rule_arr:[
    {start_time:21600,end_time:28800},{start_time:46800,end_time:54000}
  ]}`);
  await evaluate("new Promise(resolve=>setTimeout(resolve,850))");
  assert.deepEqual(await evaluate("reLaunchCalls"), ["/pages_run/runing"], "Enabled home page enters the run page exactly once");
  assert.equal(await evaluate("getComputedStyle(document.querySelector('.dzhz-run-locate')).backgroundColor"), "rgb(237, 241, 245)");
  await evaluate(`(${source})(${JSON.stringify({ ...theme, dark: true })})`);
  assert.deepEqual(await evaluate("reLaunchCalls"), ["/pages_run/runing"], "Theme reinjection must not navigate twice");
  assert.equal(await evaluate("getComputedStyle(document.querySelector('.dzhz-run-locate')).backgroundColor"), "rgb(48, 54, 64)");
  assert.equal(await evaluate("document.documentElement.getAttribute('data-dzg-dark')"), "1");
  await evaluate("new Promise(resolve=>setTimeout(resolve,50))");
  assert.ok(await evaluate("document.querySelector('#dzhz-window-hint').textContent.includes('自由跑')"));
  assert.ok(await evaluate("document.querySelector('#dzhz-window-hint').textContent.includes('06:00–08:00')"));
  assert.ok(await evaluate("document.querySelector('#dzhz-window-hint').textContent.includes('13:00–15:00')"));
  const mutations = await evaluate(`new Promise(resolve=>{
    let count=0;
    const observer=new MutationObserver(records=>count+=records.length);
    observer.observe(document.body,{childList:true,subtree:true});
    setTimeout(()=>{observer.disconnect();resolve(count)},1000);
  })`);
  assert.equal(mutations, 0, "The periodic update must not rewrite unchanged hint text");
  await evaluate("document.querySelector('.dzhz-run-locate').click()");
  assert.deepEqual(await evaluate("mapCalls"), [[17, [108.98, 34.25]]]);
  assert.equal(await evaluate("mapStatus[0].dragEnable&&mapStatus[0].touchZoom&&!mapStatus[0].doubleClickZoom"), true);
  assert.equal(await evaluate("!!document.querySelector('.dzhz-run-refresh')"), true);
  await evaluate("vm.isStart=true;document.querySelector('.dzhz-run-refresh').click();new Promise(resolve=>setTimeout(resolve,30))");
  assert.equal(await evaluate("window.marker"), 1, "A stale refresh button must not reload an active run");
  await evaluate("new Promise(resolve=>setTimeout(resolve,850))");
  assert.equal(await evaluate("!!document.querySelector('.dzhz-run-refresh')"), false, "No refresh control during a run");
  assert.equal(await evaluate("document.querySelector('#dzhz-window-hint')"), null);
  await evaluate("vm.isStart=false;vm.runTime=20;new Promise(resolve=>setTimeout(resolve,850))");
  assert.equal(await evaluate("!!document.querySelector('.dzhz-run-refresh')"), false, "Paused/unfinished runs must not reload either");
  await evaluate(`document.body.insertAdjacentHTML('beforeend','<div class="runing-modal-pass"><button class="modal_green">我知道了</button></div>');
    document.querySelector('.modal_green').click();
    document.querySelector('.runing-modal-pass').classList.add('original-reminder');
  `);
  assert.equal(await evaluate("getComputedStyle(document.querySelector('.original-reminder')).display"), "none");
  assert.equal(await evaluate("localStorage.getItem('dzhz.sports.run.rules-acknowledged.v1')"), "1");
  // A fresh page without the extension ignores its remembered opt-outs and gets no injected UI.
  await call("Page.navigate", { url: schoolUrl.replace("/pages/run/index", "/pages_run/runing") });
  for (let attempt = 0; attempt < 50; attempt++) {
    if (await evaluate("location.hash") === "#/pages_run/runing" &&
      await evaluate("document.querySelector('#dzhz-run-theme')===null")) break;
    await new Promise(resolve => setTimeout(resolve, 50));
  }
  // Hash-only navigation keeps the same document; reload simulates closing and re-entering the WebView.
  await call("Page.reload");
  for (let attempt = 0; attempt < 50; attempt++) {
    if (await evaluate("document.querySelector('uni-page-body')!==null")) break;
    await new Promise(resolve => setTimeout(resolve, 50));
  }
  await evaluate("document.body.insertAdjacentHTML('beforeend','<div class=\"runing-modal-pass\">Original reminder</div>')");
  assert.equal(await evaluate("!!document.querySelector('#dzhz-run-theme,.dzhz-run-control')"), false);
  assert.notEqual(await evaluate("getComputedStyle(document.querySelector('.runing-modal-pass')).display"), "none");
  await evaluate(`window.reLaunchCalls=[];window.uni={reLaunch:options=>reLaunchCalls.push(options.url)};
    document.body.insertAdjacentHTML('beforeend','<uni-app></uni-app><button class="run__start-btn">开始乐跑</button>');
  `);
  await evaluate(controls);
  await evaluate("new Promise(resolve=>setTimeout(resolve,120))");
  assert.deepEqual(await evaluate("reLaunchCalls"), [], "An existing run page must not be relaunched again");
  console.log("PASS: disabled pages stay original; enabled pages wait for login/config, enter the run page once, and keep optional UI working.");
  await call("Browser.close");
} finally {
  socket?.close();
  browser.kill();
  // Keep the temporary browser profile until the process exits; no user profile is used.
}
