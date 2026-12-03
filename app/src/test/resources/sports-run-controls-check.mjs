import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { spawn } from "node:child_process";

// Run with node; BROWSER_PATH can point to a local Chromium/Chrome/Edge executable.
const source = fs.readFileSync(new URL("../../main/java/com/xjtu/toolbox/sports/SportsRunWebScreen.kt", import.meta.url), "utf8");
const controls = source.match(/internal fun sportsRunWebControls\(\): String = """([\s\S]*?)"""\.trimIndent\(\)/)[1]
  .replaceAll("${'$'}", "$");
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
  await evaluate(`document.body.innerHTML='<uni-app></uni-app><div class="runing-handle"><div class="runing-handle__info"></div><div class="runing-handle__btns"><i class="runing-handle__btns-icon"></i><i class="runing-handle__btns-icon"></i></div></div><div class="runing-map"><uni-map></uni-map></div>';
    window.vm={isStart:false,runTime:0,point:{latitude:34.25,longitude:108.98},mapCtx:{}};
    window.getCurrentPages=()=>[{$vm:vm}];
    document.querySelector('uni-app').__vue__={$store:{state:{map:{mapInfo:{config:{time_rule_arr:[{start_time:1,end_time:2}]}}}}}};
    window.mapCalls=[];window.mapStatus=[];
    document.querySelector('uni-map').__vue__={_map:{setStatus:v=>mapStatus.push(v),setZoomAndCenter:(...v)=>mapCalls.push(v)}};
    window.Date=class extends Date {getHours(){return 12}getMinutes(){return 0}getSeconds(){return 0}};
    window.marker=1;
  `);
  await evaluate(controls);
  await evaluate("new Promise(resolve=>setTimeout(resolve,50))");
  assert.ok(await evaluate("document.querySelector('#dzhz-window-hint').textContent.includes('自由跑')"));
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
  console.log("PASS: scoring hint settles; active and unfinished runs cannot reload; locate restores zoom; map gestures preserved.");
  await call("Browser.close");
} finally {
  socket?.close();
  browser.kill();
  // Keep the temporary browser profile until the process exits; no user profile is used.
}
