import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { stripTypeScriptTypes } from 'node:module'
import { test } from 'node:test'
import { runInNewContext } from 'node:vm'

function loadEts(relPath, exportExpr, bindings) {
  const src = readFileSync(new URL(relPath, import.meta.url), 'utf8')
  const stripped = src
    .replace(/^import .*$/gm, '')
    .replace(/^export default class /gm, 'class ')
    .replace(/^export /gm, '')
  return runInNewContext(stripTypeScriptTypes(stripped + '\n' + exportExpr), bindings)
}

test('ScheduleNotice live view helpers handle start, monotonic update, deduplication, stop, UI polish, and entitlement error 1003500005', async () => {
  const calls = []
  const views = []
  let failStartWith = null
  const api = loadEts(
    '../../host/entry/src/main/ets/pages/ScheduleNotice.ets',
    '({ syncCampusLiveView, stopCampusLiveView })',
    {
      canIUse: () => true,
      deviceInfo: { sdkApiVersion: 24 },
      power: { isActive: () => true },
      notificationManager: {},
      wantAgent: {
        OperationType: { START_ABILITY: 1 },
        getWantAgent: async (info) => ({ info }),
      },
      liveViewManager: {
        CapsuleType: { CAPSULE_TYPE_TEXT: 1, CAPSULE_TYPE_TIMER: 2, CAPSULE_TYPE_PROGRESS: 3 },
        LayoutType: { LAYOUT_TYPE_DEFAULT: -1, LAYOUT_TYPE_PROGRESS: 3 },
        ExtensionType: { EXTENSION_TYPE_CAPSULE_TEXT: 2 },
        isLiveViewEnabled: async () => true,
        startLiveView: async (view) => {
          calls.push(['start', view.id, view.sequence, view.event])
          views.push(view)
          if (failStartWith) {
            const err = new Error('denied')
            err.code = failStartWith
            throw err
          }
          return { resultCode: 0 }
        },
        updateLiveView: async (view) => {
          calls.push(['update', view.id, view.sequence, view.event])
          views.push(view)
          return { resultCode: 0 }
        },
        stopLiveView: async (view) => {
          calls.push(['stop', view.id, view.sequence, view.event])
          return { resultCode: 0 }
        },
      },
    },
  )

  const ctx = { abilityInfo: { bundleName: 'com.xjtu.toolbox.hm' } }
  const p1 = JSON.stringify({
    id: 4101,
    event: 'QUEUE',
    sequence: 1,
    title: '计算机图形学',
    content: '15分钟后上课 · 教2楼-西403',
    capsuleText: '15分',
    clickUri: 'xjtu://schedule',
  })
  assert.equal(await api.syncCampusLiveView(ctx, p1), 'ok')
  // Verify semantic crimson color, icon, multi-segment RichText without dark-mode-breaking #FF1F2329, and extension badge.
  assert.equal(views[0].liveViewData.capsule.icon, 'schedule.svg')
  assert.equal(views[0].liveViewData.capsule.backgroundColor, '#FFAF342A')
  assert.equal(views[0].liveViewData.primary.content.length, 2)
  assert.equal(views[0].liveViewData.primary.content[0].textColor, '#FFAF342A')
  assert.equal(views[0].liveViewData.primary.content[1].textColor, undefined)
  assert.equal(views[0].liveViewData.primary.extensionData.type, 2)
  assert.equal(views[0].liveViewData.primary.extensionData.text, '15分')
  assert.equal(views[0].liveViewData.primary.layoutData.layoutType, -1)
  // Stale / duplicate sequence ignored.
  assert.equal(await api.syncCampusLiveView(ctx, p1), 'stale')
  // Next sequence updates existing active liveView with countdown timer + progress bar.
  const endMs = Date.now() + 600_000
  const p2 = JSON.stringify({ ...JSON.parse(p1), sequence: 2, capsuleText: '10分', countdownEndMs: endMs, progress: 42 })
  assert.equal(await api.syncCampusLiveView(ctx, p2), 'ok')
  assert.equal(views[1].liveViewData.capsule.type, 2)
  assert.ok(views[1].timer.time > 0 && views[1].timer.time <= 600_000)
  assert.equal(views[1].liveViewData.primary.layoutData.layoutType, 3)
  assert.equal(views[1].liveViewData.primary.layoutData.progress, 42)
  assert.ok(views[1].liveViewData.primary.aliveTime >= 15 && views[1].liveViewData.primary.aliveTime <= 600)
  // Stop closes active liveView.
  assert.equal(await api.stopCampusLiveView('4101'), 'ok')
  assert.deepEqual(calls, [
    ['start', 4101, 1, 'QUEUE'],
    ['update', 4101, 2, 'QUEUE'],
    ['stop', 4101, 3, 'QUEUE'],
  ])

  // Unsigned dev build missing LiveView entitlement degrades cleanly without throwing.
  failStartWith = 1003500005
  const p3 = JSON.stringify({ ...JSON.parse(p1), id: 4102, event: 'WORKOUT', sequence: 1, clickUri: 'xjtu://sports', paused: true })
  assert.equal(await api.syncCampusLiveView(ctx, p3), 'no_entitlement')
  assert.equal(views[2].liveViewData.capsule.backgroundColor, '#FF6B7280')
})

test('FormManager checks API >= 18 and calls formProvider.openFormManager safely', () => {
  let opened = null
  const low = loadEts(
    '../../host/entry/src/main/ets/pages/FormManager.ets',
    '({ canOpenLauncherFormManager, openLauncherFormManager })',
    {
      deviceInfo: { sdkApiVersion: 17 },
      canIUse: () => true,
      formProvider: { openFormManager: (want) => { opened = want } },
    },
  )
  assert.equal(low.canOpenLauncherFormManager(), false)
  assert.equal(low.openLauncherFormManager({ abilityInfo: { bundleName: 'com.xjtu.toolbox.hm' } }), false)
  assert.equal(opened, null)

  const high = loadEts(
    '../../host/entry/src/main/ets/pages/FormManager.ets',
    '({ canOpenLauncherFormManager, openLauncherFormManager })',
    {
      deviceInfo: { sdkApiVersion: 24 },
      canIUse: () => true,
      formProvider: { openFormManager: (want) => { opened = want } },
    },
  )
  assert.equal(high.canOpenLauncherFormManager(), true)
  assert.equal(high.openLauncherFormManager({ abilityInfo: { bundleName: 'com.xjtu.toolbox.hm' } }), true)
  assert.deepEqual(JSON.parse(JSON.stringify(opened)), {
    bundleName: 'com.xjtu.toolbox.hm',
    abilityName: 'EntryAbility',
    moduleName: 'entry',
  })
})

test('LauncherExtension handles TodoCard toggle and BalanceCard refresh silently', () => {
  const dataCalls = []
  const updates = []
  const formUpdates = []
  class FormExtensionAbility {
    constructor() {
      this.context = { filesDir: '/private' }
    }
  }
  const Ext = loadEts(
    '../../host/entry/src/main/ets/forms/LauncherExtension.ets',
    'LauncherExtension',
    {
      FormExtensionAbility,
      formInfo: { FormParam: { IDENTITY_KEY: 'id', WIDTH_KEY: 'w', HEIGHT_KEY: 'h' } },
      registerLauncher: () => true,
      cancelFormRead: () => {},
      launcherData: (_dir, kind) => {
        dataCalls.push(kind)
        return { kind }
      },
      formProvider: {
        updateForm: async (id, data) => { updates.push([id, data]) },
      },
      updateForms: async (_dir, name) => { formUpdates.push(name) },
    },
  )

  const todoExt = new Ext()
  todoExt.formName = 'TodoCard'
  const validRef = 'a'.repeat(64)
  todoExt.onFormEvent('10', JSON.stringify({ toggleTodo: 'invalid' }))
  assert.equal(dataCalls.length, 0)
  todoExt.onFormEvent('10', JSON.stringify({ toggleTodo: validRef }))
  assert.deepEqual(dataCalls, [`TodoCard:toggle:${validRef}`])
  assert.deepEqual(formUpdates, ['TodoCard'])

  const balanceExt = new Ext()
  balanceExt.formName = 'BalanceCard'
  balanceExt.onFormEvent('11', JSON.stringify({ refresh: '0' }))
  assert.equal(dataCalls.length, 1)
  balanceExt.onFormEvent('11', JSON.stringify({ refresh: '1' }))
  assert.deepEqual(dataCalls, [`TodoCard:toggle:${validRef}`, 'BalanceCard:refresh'])
})
