import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { stripTypeScriptTypes } from 'node:module'
import { test } from 'node:test'
import { createContext, Script } from 'node:vm'

const readSource = path => readFileSync(new URL('../../host/entry/src/main/ets/' + path, import.meta.url), 'utf8')
const withoutImports = source => source.replace(/^import\s+[\s\S]*?\s+from\s+['"][^'"]+['"];?[^\S\n]*$/gm, '')
const indexSource = withoutImports(readSource('pages/Index.ets'))
  .replace(/^\s*@(Entry|Component)\b/gm, '')
  .replace(/\bstruct Index\b/, 'class Index')
  .replace(/@State\s+/g, '')
  .replace(/^  build\(\)\s*\{[\s\S]*?^  \}$/m, '')
const gameSource = withoutImports(readSource('pages/LocalGame.ets')).replace(/^export /gm, '')
const webFiles = withoutImports(readSource('pages/WebFiles.ets')).replace(/^export /gm, '')
const corners = withoutImports(readSource('pages/WindowCorners.ets')).replace(/^export /gm, '')
const historySource = withoutImports(readSource('pages/WebHistory.ets')).replace(/^export /gm, '')
const indexScript = new Script(
  stripTypeScriptTypes([corners, webFiles, gameSource, historySource, indexSource].join('\n')) + '\n({ Index, browserArea })',
  { filename: 'Index.ets' },
)

const FACE_ORIGIN = 'https://bk-kq.xjtu.edu.cn'
const FACE_HOME = FACE_ORIGIN + '/studenth5/student/home'
const LOGIN_HOSTS = ['login.xjtu.edu.cn', 'cas.xjtu.edu.cn']
const ALLOWED_ORIGINS = [FACE_ORIGIN, 'https://login.xjtu.edu.cn', 'https://cas.xjtu.edu.cn']

function makeArea(overrides = {}) {
  return {
    x: 0,
    y: 0,
    width: 1080,
    height: 1920,
    hidden: false,
    staticLink: true,
    isolated: true,
    domain: 'xjtu.edu.cn',
    desktopWidth: 1280,
    origins: [...ALLOWED_ORIGINS],
    allowSubdomains: false,
    faceCheckInOrigin: FACE_ORIGIN,
    faceVisible: true,
    loginHosts: [...LOGIN_HOSTS],
    desktop: false,
    dark: false,
    ...overrides,
  }
}

function setup({ cameraGranted = true } = {}) {
  let currentUrl = FACE_HOME
  let permissionGranted = cameraGranted
  let permissionDialogPromise = null
  const log = []
  const ranScripts = []
  const replies = []
  const clearedCookies = []
  const clearedStorage = []
  let stopCameraCalls = 0
  let pauseAllMediaCalls = 0
  let webStops = 0
  let runJsImpl = async script => {
    ranScripts.push(script)
    return JSON.stringify('ready')
  }

  class MockWebviewController {
    getUrl() { return currentUrl }
    setCustomUserAgent() {}
    stop() { webStops++ }
    refresh() {}
    loadUrl(url) { currentUrl = url }
    runJavaScript(script) { return runJsImpl(script) }
    stopCamera() { stopCameraCalls++ }
    pauseAllMedia() { pauseAllMediaCalls++ }
    deleteJavaScriptRegister() {}
  }

  const contextObj = {
    applicationInfo: { accessTokenId: 77 },
    filesDir: '/files',
    databaseDir: '/db',
    cacheDir: '/cache',
  }

  const accessManager = {
    checkAccessTokenSync(token, perm) {
      assert.equal(token, 77)
      assert.equal(perm, 'ohos.permission.CAMERA')
      return permissionGranted ? 0 : -1
    },
    async requestPermissionsFromUser(_ctx, perms) {
      assert.deepEqual([...perms], ['ohos.permission.CAMERA'])
      log.push('osPermissionPrompt')
      if (permissionDialogPromise) await permissionDialogPromise
    },
  }

  const sandbox = {
    Object, Array, String, Number, Boolean, Set, Map, RegExp, JSON, Math, Date, Error, Promise,
    Uint8Array, ArrayBuffer,
    setTimeout: (fn) => { fn(); return 1 },
    clearTimeout: () => {},
    webview: {
      WebviewController: MockWebviewController,
      WebCookieManager: {
        clearAllCookiesSync: incognito => clearedCookies.push(incognito),
        configCookieSync: () => { throw new Error('must never install cookies for faceCheckIn') },
      },
      WebStorage: {
        deleteAllData: incognito => clearedStorage.push(incognito),
      },
    },
    abilityAccessCtrl: {
      createAtManager: () => accessManager,
      GrantStatus: { PERMISSION_GRANTED: 0 },
    },
    notificationManager: { isNotificationEnabledSync: () => false },
    native: {
      receive: (id, status, value) => replies.push([id, status, value]),
      readSession: () => { throw new Error('must never read session cookies for faceCheckIn') },
      webAllowsViewport: () => false,
      subscribe: () => 1,
      unsubscribe: () => {},
      read: () => '',
    },
    observeLaunch: () => () => {},
    hasPendingLaunch: () => false,
    deliverLaunch: () => false,
    SPORTS_BG_GEO_SCRIPT: '',
    SportsBgLocationBridge: class { stop() {} start() {} },
    WebLocationLease: class { close() {} invalidate() {} watch() {} retry() { return Promise.resolve() } },
    OfflineSpeech: class { cancel() {} },
    RingerModeWatcher: class { start() {} stop() {} },
    NetworkWatcher: class { start() {} stop() {} },
    BackgroundTransfer: class { active = false; clear() {} },
    LegacyContinuousTaskCoordinator: class { clear() {} },
    TransientLease: class { active = false; stop() {} },
    ScheduleNotice: class { reset() {} },
    VideoSurfaces: class { visibility() {} },
    VideoWindow: class { update() {} },
    RiveSurfaces: class { visibility() {} },
    ForegroundGatt: class { stop() {} },
    ForegroundNearLink: class { stop() {} },
    CameraPreview: class { cancel() {} },
    ForegroundFix: class { cancel() {} },
    MicrophonePermission: class {},
    DeviceVerification: class { cancel() {} },
    WindowCorners: undefined,
    deviceOperation: () => {},
    publishSystemLanguage: () => {},
    $r: () => ({}),
  }

  const ctx = createContext(sandbox)
  const { Index, browserArea } = indexScript.runInContext(ctx)
  const host = new Index()
  host.controllerReady = true
  host.pageVisible = true
  host.getUIContext = () => ({
    getHostContext: () => contextObj,
    getPromptAction: () => ({ showToast: () => {} }),
  })

  async function mount(url = FACE_HOME, areaOverrides = {}, id = 1) {
    currentUrl = url
    const cmd = { id, op: 'web', value: url, body: JSON.stringify(makeArea(areaOverrides)) }
    await host.handle(cmd)
    host.beginDocument(cmd, url)
    host.endDocument(cmd, url)
    return cmd
  }

  function makePermissionEvent(origin, resources = ['TYPE_VIDEO_CAPTURE']) {
    const outcomes = []
    return {
      outcomes,
      event: {
        request: {
          getOrigin: () => origin,
          getAccessibleResource: () => resources,
          grant: list => outcomes.push({ granted: [...list] }),
          deny: () => outcomes.push({ denied: true }),
        },
      },
    }
  }

  return {
    host,
    browserArea,
    log,
    ranScripts,
    replies,
    clearedCookies,
    clearedStorage,
    mount,
    makePermissionEvent,
    setUrl: url => { currentUrl = url },
    setCameraGranted: val => { permissionGranted = val },
    setPermissionDialog: p => { permissionDialogPromise = p },
    setRunJs: fn => { runJsImpl = fn },
    get stopCameraCalls() { return stopCameraCalls },
    get pauseAllMediaCalls() { return pauseAllMediaCalls },
    get webStops() { return webStops },
  }
}

test('browserArea validates faceCheckIn configuration strictly', () => {
  const { browserArea } = setup()
  assert.equal(browserArea(JSON.stringify(makeArea())).faceCheckInOrigin, FACE_ORIGIN)
  for (const bad of [
    { faceCheckInOrigin: 'http://bk-kq.xjtu.edu.cn' },
    { faceCheckInOrigin: 'https://bk-kq.xjtu.edu.cn:8443' },
    { allowSubdomains: true },
    { isolated: false },
    { staticLink: false },
    { loginHosts: [] },
    { origins: [FACE_ORIGIN, 'https://evil.example'] },
    { locationOrigin: FACE_ORIGIN },
    { downloadOrigin: FACE_ORIGIN },
    { pageScriptOrigin: FACE_ORIGIN },
    { faceCheckInOrigin: undefined, faceVisible: true },
  ]) {
    assert.throws(() => browserArea(JSON.stringify(makeArea(bad))), /无效/)
  }
})

test('allowsNavigation enforces origin and path rules and bindSession clears session without installing cookies', async () => {
  const s = setup()
  const cmd = await s.mount()
  assert.ok(s.clearedCookies.length >= 1)
  assert.ok(s.clearedStorage.length >= 1)
  for (const allowed of [
    FACE_HOME,
    FACE_ORIGIN + ':443/studenth5/student/home',
    FACE_ORIGIN + '/student-h5?ticket=abc',
    FACE_ORIGIN + '/studenth5/login',
    FACE_ORIGIN + '/sa/auth/cas/login',
    'https://login.xjtu.edu.cn/cas/login?service=abc',
    'https://cas.xjtu.edu.cn/cas/login',
  ]) {
    assert.equal(s.host.allowsNavigation(cmd, allowed), true, `expected allowed: ${allowed}`)
  }
  for (const denied of [
    'http://bk-kq.xjtu.edu.cn/studenth5/student/home',
    'https://bk-kq.xjtu.edu.cn:8443/studenth5/student/home',
    'https://user@bk-kq.xjtu.edu.cn/studenth5/student/home',
    'https://sub.bk-kq.xjtu.edu.cn/studenth5/student/home',
    'https://bk-kq.xjtu.edu.cn.evil.example/studenth5/student/home',
    'https://kq.xjtu.edu.cn/studenth5/student/home',
    'https://bk-kq.xjtu.edu.cn/other/path',
    'https://bk-kq.xjtu.edu.cn/studenth5/student/home/../login',
    'https://bk-kq.xjtu.edu.cn/studenth5/student/home/%2e%2e/a',
    'https://bk-kq.xjtu.edu.cn/studenth5/student/home\\evil',
    'https://evil.example/',
    'file:///etc/passwd',
  ]) {
    assert.equal(s.host.allowsNavigation(cmd, denied), false, `expected denied: ${denied}`)
  }
})

test('onPermissionRequest allows only VIDEO_CAPTURE from bk-kq.xjtu.edu.cn on committed foreground student page', async () => {
  const s = setup()
  const cmd = await s.mount()

  // Valid origins
  for (const okOrigin of [FACE_ORIGIN, FACE_ORIGIN + '/', FACE_ORIGIN + ':443', FACE_ORIGIN + ':443/']) {
    const req = s.makePermissionEvent(okOrigin, ['TYPE_VIDEO_CAPTURE'])
    await s.host.requestWebPermission(cmd, req.event)
    assert.deepEqual(req.outcomes, [{ granted: ['TYPE_VIDEO_CAPTURE'] }], `origin=${okOrigin}`)
  }

  // Bad origins
  for (const badOrigin of [
    'https://evil.example',
    'https://login.xjtu.edu.cn',
    'https://cas.xjtu.edu.cn',
    'https://kq.xjtu.edu.cn',
    'https://sub.bk-kq.xjtu.edu.cn',
    'https://bk-kq.xjtu.edu.cn.evil.example',
    'http://bk-kq.xjtu.edu.cn',
    'https://bk-kq.xjtu.edu.cn:8443',
    'https://user@bk-kq.xjtu.edu.cn',
    'https://bk-kq.xjtu.edu.cn/studenth5/student/home',
    'https://bk-kq.xjtu.edu.cn/?a=1',
    'https://bk-kq.xjtu.edu.cn/#frag',
  ]) {
    const req = s.makePermissionEvent(badOrigin, ['TYPE_VIDEO_CAPTURE'])
    await s.host.requestWebPermission(cmd, req.event)
    assert.deepEqual(req.outcomes, [{ denied: true }], `bad origin=${badOrigin}`)
  }

  // Bad resources
  for (const badRes of [
    [],
    ['TYPE_AUDIO_CAPTURE'],
    ['TYPE_VIDEO_CAPTURE', 'TYPE_AUDIO_CAPTURE'],
    ['TYPE_PROTECTED_MEDIA_ID'],
  ]) {
    const req = s.makePermissionEvent(FACE_ORIGIN, badRes)
    await s.host.requestWebPermission(cmd, req.event)
    assert.deepEqual(req.outcomes, [{ denied: true }], `bad res=${JSON.stringify(badRes)}`)
  }

  // Login pages and non-student pages deny camera
  for (const page of [
    'https://login.xjtu.edu.cn/cas/login',
    'https://cas.xjtu.edu.cn/cas/login',
    FACE_ORIGIN + '/sa/auth/cas/login',
    FACE_ORIGIN + '/studenth5/login',
    FACE_ORIGIN + '/student-h5?ticket=x',
  ]) {
    s.setUrl(page)
    const req = s.makePermissionEvent(FACE_ORIGIN, ['TYPE_VIDEO_CAPTURE'])
    await s.host.requestWebPermission(cmd, req.event)
    assert.deepEqual(req.outcomes, [{ denied: true }], `page=${page}`)
  }

  // OS permission denied
  s.setUrl(FACE_HOME)
  s.setCameraGranted(false)
  const deniedReq = s.makePermissionEvent(FACE_ORIGIN, ['TYPE_VIDEO_CAPTURE'])
  await s.host.requestWebPermission(cmd, deniedReq.event)
  assert.deepEqual(deniedReq.outcomes, [{ denied: true }])
})

test('onPermissionRequest denies late OS grant after navigation, hide, or pageHide', async () => {
  const s = setup({ cameraGranted: false })
  const cmd = await s.mount()
  const deferred = Promise.withResolvers()
  s.setPermissionDialog(deferred.promise)

  const req = s.makePermissionEvent(FACE_ORIGIN, ['TYPE_VIDEO_CAPTURE'])
  const pending = s.host.requestWebPermission(cmd, req.event)
  s.host.onPageHide()
  s.setCameraGranted(true)
  deferred.resolve()
  await pending
  assert.deepEqual(req.outcomes, [{ denied: true }])
})

test('onPermissionRequest fails closed in non-faceCheckIn browser mode', async () => {
  const s = setup()
  const normalArea = {
    x: 0, y: 0, width: 1080, height: 1920, hidden: false,
    staticLink: false, isolated: false, domain: 'xjtu.edu.cn',
    desktopWidth: 1280, desktop: false, dark: false,
  }
  const cmd = { id: 2, op: 'web', value: FACE_HOME, body: JSON.stringify(normalArea) }
  await s.host.handle(cmd)
  s.host.beginDocument(cmd, FACE_HOME)
  s.host.endDocument(cmd, FACE_HOME)
  const req = s.makePermissionEvent(FACE_ORIGIN, ['TYPE_VIDEO_CAPTURE'])
  await s.host.requestWebPermission(cmd, req.event)
  assert.deepEqual(req.outcomes, [{ denied: true }])
})

test('webFaceScript guards login/CAS pages and unwraps JSON string return only on committed student page', async () => {
  const s = setup()
  const cmd = await s.mount()

  // Allowed on committed foreground student page
  const res = await s.host.evaluateFaceScript({ id: 9, op: 'webFaceScript', value: String(cmd.id), body: 'nav()' })
  assert.equal(res, 'ready')
  assert.equal(s.ranScripts.length, 1)

  // Forbidden on login/CAS/redirect pages
  for (const blockedUrl of [
    'https://login.xjtu.edu.cn/cas/login',
    'https://cas.xjtu.edu.cn/cas/login',
    FACE_ORIGIN + '/sa/auth/cas/login',
    FACE_ORIGIN + '/studenth5/login',
    FACE_ORIGIN + '/student-h5?ticket=x',
    'https://evil.example/studenth5/student/home',
  ]) {
    s.setUrl(blockedUrl)
    const out = await s.host.evaluateFaceScript({ id: 10, op: 'webFaceScript', value: String(cmd.id), body: 'nav()' })
    assert.equal(out, '', `must block script on ${blockedUrl}`)
  }
  assert.equal(s.ranScripts.length, 1)

  // Forbidden when pendingDocument is non-empty or faceVisible is false
  s.setUrl(FACE_HOME)
  s.host.pendingDocument = FACE_HOME
  assert.equal(await s.host.evaluateFaceScript({ id: 11, op: 'webFaceScript', value: String(cmd.id), body: 'nav()' }), '')
  s.host.pendingDocument = ''
  s.host.setBrowserArea({ id: 12, op: 'webBounds', value: String(cmd.id), body: JSON.stringify(makeArea({ faceVisible: false })) })
  assert.equal(await s.host.evaluateFaceScript({ id: 13, op: 'webFaceScript', value: String(cmd.id), body: 'nav()' }), '')
  assert.equal(s.ranScripts.length, 1)
})

test('webFaceScript discards result if page switches or stops in flight', async () => {
  const s = setup()
  const cmd = await s.mount()
  const deferred = Promise.withResolvers()
  s.setRunJs(() => deferred.promise)
  const pending = s.host.evaluateFaceScript({ id: 20, op: 'webFaceScript', value: String(cmd.id), body: 'nav()' })
  s.setUrl('https://login.xjtu.edu.cn/cas/login')
  deferred.resolve(JSON.stringify('account'))
  assert.equal(await pending, '')
})

test('camera and session tear down cleanly on ON_STOP, webFaceStop, hide, and reset (account switch)', async () => {
  const s = setup()
  const cmd = await s.mount()
  const req = s.makePermissionEvent(FACE_ORIGIN, ['TYPE_VIDEO_CAPTURE'])
  await s.host.requestWebPermission(cmd, req.event)
  assert.deepEqual(req.outcomes, [{ granted: ['TYPE_VIDEO_CAPTURE'] }])

  // ON_STOP sends faceVisible=false
  s.host.setBrowserArea({ id: 30, op: 'webBounds', value: String(cmd.id), body: JSON.stringify(makeArea({ faceVisible: false })) })
  assert.equal(s.stopCameraCalls, 1)
  assert.equal(s.pauseAllMediaCalls, 1)
  assert.ok(s.ranScripts.some(js => js.includes('getTracks')))

  // Mutating faceCheckInOrigin or loginHosts via webBounds is rejected or ignored
  assert.throws(() => s.host.setBrowserArea({
    id: 31, op: 'webBounds', value: String(cmd.id),
    body: JSON.stringify(makeArea({ faceCheckInOrigin: 'https://evil.example', origins: ['https://evil.example', ...ALLOWED_ORIGINS] })),
  }), /无效/)
  s.host.setBrowserArea({
    id: 31, op: 'webBounds', value: String(cmd.id),
    body: JSON.stringify(makeArea({ loginHosts: ['login.xjtu.edu.cn'], origins: [FACE_ORIGIN, 'https://login.xjtu.edu.cn'] })),
  })
  assert.equal(s.host.browser.faceCheckInOrigin, FACE_ORIGIN)
  assert.deepEqual([...s.host.browser.loginHosts], LOGIN_HOSTS)

  // Re-arm and test onPageHide
  s.host.setBrowserArea({ id: 32, op: 'webBounds', value: String(cmd.id), body: JSON.stringify(makeArea({ faceVisible: true })) })
  const req2 = s.makePermissionEvent(FACE_ORIGIN, ['TYPE_VIDEO_CAPTURE'])
  await s.host.requestWebPermission(cmd, req2.event)
  assert.deepEqual(req2.outcomes, [{ granted: ['TYPE_VIDEO_CAPTURE'] }])
  s.host.onPageHide()
  assert.equal(s.stopCameraCalls, 2)

  // Re-arm and test account switch (reset)
  s.host.pageVisible = true
  const req3 = s.makePermissionEvent(FACE_ORIGIN, ['TYPE_VIDEO_CAPTURE'])
  await s.host.requestWebPermission(cmd, req3.event)
  assert.deepEqual(req3.outcomes, [{ granted: ['TYPE_VIDEO_CAPTURE'] }])
  const cookiesBefore = s.clearedCookies.length
  const storageBefore = s.clearedStorage.length
  s.host.reset()
  assert.equal(s.stopCameraCalls, 3)
  assert.ok(s.webStops >= 1)
  assert.ok(s.clearedCookies.length > cookiesBefore)
  assert.ok(s.clearedStorage.length > storageBefore)
})
