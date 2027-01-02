import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { stripTypeScriptTypes } from 'node:module'
import { test } from 'node:test'
import { runInNewContext } from 'node:vm'

const readDevice = () => stripTypeScriptTypes(
  readFileSync(new URL('../../host/entry/src/main/ets/pages/Device.ets', import.meta.url), 'utf8')
    .replace(/^import .*$/gm, '')
    .replace(/^export /gm, ''),
)

test('collectDeviceCapabilities reports API thresholds, normalized deviceType, and SysCaps', () => {
  const collect = runInNewContext(readDevice() + '\ncollectDeviceCapabilities', {
    deviceInfo: { sdkApiVersion: 26, deviceType: 'Tablet' },
    canIUse: cap =>
      cap === 'SystemCapability.Communication.NearLink.Core' ||
      cap === 'SystemCapability.Ability.Form' ||
      cap === 'SystemCapability.LiveView.LiveViewService',
  })
  assert.deepEqual(JSON.parse(JSON.stringify(collect())), {
    apiLevel: 26,
    deviceType: 'tablet',
    supportsNearLink: true,
    supportsPinLauncherCard: true,
    supportsLiveUpdates: true,
    supportsXiaoyiIntents: true,
    supportsDirectCalendarEdit: true,
  })

  const collectNoLiveView = runInNewContext(readDevice() + '\ncollectDeviceCapabilities', {
    deviceInfo: { sdkApiVersion: 26, deviceType: 'phone' },
    canIUse: cap => cap === 'SystemCapability.Ability.Form',
  })
  assert.equal(collectNoLiveView().supportsLiveUpdates, false)
  assert.equal(collectNoLiveView().supportsDirectCalendarEdit, true)
})

test('collectDeviceCapabilities disables gated features on older API levels and missing SysCaps', () => {
  const collect = runInNewContext(readDevice() + '\ncollectDeviceCapabilities', {
    deviceInfo: { sdkApiVersion: 17, deviceType: 'phone' },
    canIUse: () => false,
  })
  assert.deepEqual(JSON.parse(JSON.stringify(collect())), {
    apiLevel: 17,
    deviceType: 'phone',
    supportsNearLink: false,
    supportsPinLauncherCard: false,
    supportsLiveUpdates: false,
    supportsXiaoyiIntents: false,
    supportsDirectCalendarEdit: false,
  })

  const collect20 = runInNewContext(readDevice() + '\ncollectDeviceCapabilities', {
    deviceInfo: { sdkApiVersion: 20, deviceType: '2in1' },
    canIUse: cap => cap === 'SystemCapability.Ability.Form',
  })
  assert.deepEqual(JSON.parse(JSON.stringify(collect20())), {
    apiLevel: 20,
    deviceType: '2in1',
    supportsNearLink: false,
    supportsPinLauncherCard: true,
    supportsLiveUpdates: false,
    supportsXiaoyiIntents: true,
    supportsDirectCalendarEdit: false,
  })
})

test('collectDeviceCapabilities degrades cleanly when deviceInfo or canIUse throws', () => {
  const collect = runInNewContext(readDevice() + '\ncollectDeviceCapabilities', {
    deviceInfo: {
      get sdkApiVersion() { throw new Error('unavailable') },
      get deviceType() { throw new Error('unavailable') },
    },
    canIUse() { throw new Error('unavailable') },
  })
  assert.deepEqual(JSON.parse(JSON.stringify(collect())), {
    apiLevel: 0,
    deviceType: 'phone',
    supportsNearLink: false,
    supportsPinLauncherCard: false,
    supportsLiveUpdates: false,
    supportsXiaoyiIntents: false,
    supportsDirectCalendarEdit: false,
  })
})
