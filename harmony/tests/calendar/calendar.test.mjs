// Run from the repository root with Node 24+:
// node --test --test-isolation=none harmony/tests/calendar/calendar.test.mjs
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { stripTypeScriptTypes } from 'node:module'
import { test } from 'node:test'
import { Script } from 'node:vm'

// Run production ArkTS logic with in-memory implementations of the HarmonyOS kits.
const source = new URL('../../host/entry/src/main/ets/pages/Calendar.ets', import.meta.url)
const code = readFileSync(source, 'utf8')
const files = readFileSync(new URL('Files.ets', source), 'utf8')
const script = new Script(
  stripTypeScriptTypes((files + '\n' + code).replace(/^import .*$/gm, '').replace(/^export /gm, '')) +
    '\n({ calendarOperation, calendarSyncAuthStatus, calendarSyncPermission, previewCalendarEvent, writeCalendarEvent, calendarSyncListWritable, calendarSyncResolveDestination, calendarSyncReadTerm, calendarSyncApplyTermPlan, calendarSyncSetColor })',
  { filename: source.pathname },
)
const fixture = readFileSync(new URL('timetable.ics', import.meta.url), 'utf8')
const accountNamespace = '232b97d7-94ee-49a6-bfc4-6666cfa382b4'
const otherNamespace = 'c9629b03-9ba3-46d8-acb8-3cca8383a684'
const uid = '3ec21c94-7db8-4a1b-af50-3fa2d87951c0'
const term = '2026-2027-1'
const ownedName = 'com.xjtu.toolbox.harmony.schedule.v2.' + accountNamespace
const identifier = ['dzhz/schedule/v2/self-created', accountNamespace, term, uid].join('/')
const legacyName = 'com.xjtu.toolbox.harmony.schedule'
const legacyRecord = { id: 42, identifier: 'dzhz/schedule/v1/' + term + '/old@xjtu-toolbox', title: '旧课表' }
const read = 'ohos.permission.READ_CALENDAR'
const write = 'ohos.permission.WRITE_CALENDAR'
const key = { source: 'self-created', accountNamespace, term, uid }
const sample = {
  title: '自建课程', location: '西楼 201', description: '第一行\n第二行',
  startMs: Date.parse('2026-09-07T00:00:00Z'), endMs: Date.parse('2026-09-07T01:50:00Z'),
}

function setup() {
  const state = {
    calendars: [], permissions: [], listings: 0, reads: [], creations: [], writes: [],
    supported: true, denied: null, fault: null, selected: null, opened: 0,
    granted: new Set([read, write]), active: true,
  }
  let nextCalendarId = 1
  let nextEventId = 100

  function failAt(stage) {
    if (state.fault === stage) throw new Error('日历平台故障详情')
  }

  function seed(name, records = [], type = 'local', displayName = '岱宗盒子课表') {
    const calendar = {
      id: nextCalendarId++,
      records: structuredClone(records),
      displayName,
      config: null,
      getAccount: () => ({ name, type, displayName: calendar.displayName }),
      async setConfig(cfg) {
        failAt('config')
        calendar.config = structuredClone(cfg)
      },
      async getEvents(filter, keys) {
        if (arguments.length > 1 && filter === undefined) throw new Error('401 type error')
        state.reads.push(name)
        failAt('events')
        if (state.fault === 'leave-during-read') state.active = false
        if (state.fault === 'revoke-before-delete' && filter !== undefined) state.granted.delete(write)
        return calendar.records.filter(row => filter === undefined || filter.includes(row.id)).map(row =>
          Object.fromEntries(Array.from(keys ?? Object.keys(row)).filter(field => field in row).map(field => [field, row[field]])))
      },
      async addEvent(event) {
        assert.equal(event.id, undefined)
        state.writes.push(['add', name])
        failAt('add')
        if (state.fault === 'bad-id') return -1
        const id = nextEventId++
        calendar.records.push({ ...structuredClone(event), id })
        failAt('added-before-error')
        return id
      },
      async updateEvent(event) {
        const index = calendar.records.findIndex(row => row.id === event.id)
        assert.ok(index >= 0)
        state.writes.push(['update', name, event.id])
        failAt('update')
        calendar.records[index] = structuredClone(event)
      },
      async deleteEvent(eventId) {
        const index = calendar.records.findIndex(row => row.id === eventId)
        assert.ok(index >= 0)
        state.writes.push(['delete', name, eventId])
        failAt('delete')
        calendar.records.splice(index, 1)
      },
    }
    state.calendars.push(calendar)
    return calendar
  }

  const legacy = seed(legacyName, [legacyRecord])
  const manager = {
    async getAllCalendars() {
      state.listings++
      failAt('list')
      return state.calendars
    },
    async createCalendar(account) {
      state.creations.push(structuredClone(account))
      failAt('create')
      if (state.fault === 'wrong-calendar') return legacy
      return seed(account.name, [], account.type, account.displayName)
    },
  }
  const permissions = {
    checkAccessTokenSync(_token, permission) { return state.granted.has(permission) ? 0 : -1 },
    async requestPermissionsFromUser(_context, requested) {
      state.permissions.push(Array.from(requested))
      failAt('permissions')
      if (state.denied === 'incomplete') return { authResults: [] }
      return { authResults: requested.map(name => {
        if (name === state.denied) return -1
        state.granted.add(name)
        return 0
      }) }
    },
  }

  // Short reads split UTF-8 code points, so the picker must assemble the original bytes.
  let offset = 0
  const fs = {
    OpenMode: { READ_ONLY: 0 },
    async open(uri, mode) {
      assert.equal(uri, 'file://docs/term.ics')
      assert.equal(mode, 0)
      offset = 0
      state.opened++
      return { fd: 7 }
    },
    async stat() { return { size: state.selected.length } },
    async read(_fd, buffer, { length }) {
      if (state.fault === 'short-file') return 0
      const bytes = state.selected.subarray(offset, offset + Math.min(length, 13))
      new Uint8Array(buffer).set(bytes)
      offset += bytes.length
      return bytes.length
    },
    async close() { state.opened-- },
  }
  const {
    calendarOperation, calendarSyncAuthStatus, calendarSyncPermission,
    previewCalendarEvent, writeCalendarEvent, calendarSyncListWritable,
    calendarSyncResolveDestination, calendarSyncReadTerm, calendarSyncApplyTermPlan,
    calendarSyncSetColor,
  } = script.runInNewContext({
    cal: {
      CalendarType: { LOCAL: 'local' }, EventType: { NORMAL: 0 },
      EventFilter: { filterById: ids => ids }, getCalendarManager: () => manager,
    },
    canIUse: capability => capability === 'SystemCapability.Applications.CalendarData' && state.supported,
    abilityAccessCtrl: { GrantStatus: { PERMISSION_GRANTED: 0 }, createAtManager: () => permissions },
    fs,
    util: { TextDecoder: { create: (...args) => ({ decodeToString: bytes => new TextDecoder(...args).decode(bytes) }) } },
    picker: {
      DocumentViewPicker: class {
        async select(options) {
          assert.equal(options.maxSelectNumber, 1)
          assert.equal(options.fileSuffixFilters.join(), '日历文件|.ics')
          return state.selected ? ['file://docs/term.ics'] : []
        }
      },
    },
  })
  const context = { applicationInfo: { accessTokenId: 100 } }
  const keyFields = (extra = {}) => Object.fromEntries(Object.entries({ ...key, ...extra })
    .filter(([name]) => name in key))
  const values = (extra = {}, original = sample) => Object.fromEntries(Object.entries({ ...original, ...extra })
    .filter(([name]) => name in sample))
  const writeOne = body => writeCalendarEvent(context, JSON.stringify(body), () => state.active)
  const newDisplayName = fields => `岱宗盒子课表（样例 · ${keyFields(fields).accountNamespace.slice(0, 8)}）`
  const review = (fields = {}) => previewCalendarEvent(context, JSON.stringify({
    key: keyFields(fields), newDisplayName: newDisplayName(fields),
  }), () => state.active).then(JSON.parse)
  const destination = fields => {
    const name = 'com.xjtu.toolbox.harmony.schedule.v2.' + keyFields(fields).accountNamespace
    const existing = state.calendars.find(calendar => {
      const account = calendar.getAccount()
      return account.type === 'local' && account.name === name
    })
    return existing ? { calendarId: existing.id, displayName: existing.displayName }
      : { displayName: newDisplayName(fields) }
  }
  return {
    state, legacy, seed,
    records: () => state.calendars.find(calendar => {
      const { name, type } = calendar.getAccount()
      return name === ownedName && type === 'local'
    })?.records,
    command: (op, value, body) => calendarOperation(context, op, value, body),
    authStatus: mode => calendarSyncAuthStatus(context, mode),
    permission: mode => calendarSyncPermission(context, mode),
    listWritable: body => calendarSyncListWritable(context, JSON.stringify(body), () => state.active).then(JSON.parse),
    resolveDest: body => calendarSyncResolveDestination(context, JSON.stringify(body), () => state.active).then(JSON.parse),
    readTerm: body => calendarSyncReadTerm(context, JSON.stringify(body), () => state.active).then(JSON.parse),
    applyTermPlan: body => calendarSyncApplyTermPlan(context, JSON.stringify(body), () => state.active).then(JSON.parse),
    setColor: body => calendarSyncSetColor(context, JSON.stringify(body), () => state.active),
    review,
    preview: fields => review(fields).then(result => result.matches),
    writeOne,
    add: (fields = {}) => writeOne({ key: keyFields(fields), fields: values(fields), destination: destination(fields) }).then(Number),
    update: (eventId, fields = {}, previous = sample) => writeOne({
      key: keyFields(fields), fields: values({ title: '已更新日程', ...fields }, previous), previous: { eventId, fields: previous },
      destination: destination(fields).calendarId ? destination(fields) : { calendarId: 999, displayName: '岱宗盒子课表' },
    }).then(Number),
  }
}

test('writing the same four courses for a second account leaves the first account and legacy events intact', async () => {
  const { add, records, legacy, state } = setup()
  const ids = [0, 1, 2, 3].map(i => uid.slice(0, -1) + i)
  for (const key of ids) await add({ uid: key })
  const before = structuredClone(records())
  assert.equal(before.length, 4)
  for (const key of ids) await add({ uid: key, accountNamespace: otherNamespace, title: '另一账号的课程' })
  assert.deepEqual(records(), before)
  const other = state.calendars.find(calendar => calendar.getAccount().name.endsWith(otherNamespace))
  assert.equal(other.records.length, 4)
  assert.equal(state.creations[0].displayName, '岱宗盒子课表（样例 · 232b97d7）')
  assert.equal(state.creations[1].displayName, '岱宗盒子课表（样例 · c9629b03）')
  assert.deepEqual(legacy.records, [legacyRecord])
})

test('the string command accepts only calendarPick and never accesses CalendarKit', async () => {
  const { state, command, legacy } = setup()
  state.supported = false
  await assert.rejects(command('calendarPick', ''), /已取消/)
  state.selected = Buffer.from(fixture)
  assert.equal(await command('calendarPick', ''), fixture)
  assert.equal(state.opened, 0)
  state.supported = true
  for (const op of ['calendarSync', 'calendarClear', 'calendarList', 'calendarSyncRemove', 'calendarSyncDelete',
    'add', 'update', 'writeCalendarEvent']) {
    await assert.rejects(command(op, term, JSON.stringify(sample)), /参数无效/)
  }
  assert.deepEqual(state.permissions, [])
  assert.equal(state.listings, 0)
  assert.deepEqual(state.writes, [])
  assert.deepEqual(legacy.records, [legacyRecord])
})

test('invalid, oversized and truncated picker selections close the file', async () => {
  const { state, command } = setup()
  for (const data of [Buffer.alloc(0), Buffer.alloc(5 * 1024 * 1024 + 1), Buffer.from([0xff]), Buffer.from('a\0b')]) {
    state.selected = data
    await assert.rejects(command('calendarPick', ''), /日历/)
    assert.equal(state.opened, 0)
  }
  state.selected = Buffer.from(fixture)
  state.fault = 'short-file'
  await assert.rejects(command('calendarPick', ''), /读取不完整/)
  assert.equal(state.opened, 0)
  assert.deepEqual(state.permissions, [])
})

test('single account can retain the original display name without changing ownership', async () => {
  const { writeOne, state, review } = setup()
  const destination = { displayName: '岱宗盒子课表' }
  await writeOne({ key, fields: sample, destination })
  assert.equal(state.creations[0].name, ownedName)
  assert.equal((await review()).destination.displayName, destination.displayName)
})

test('only one structured self-created event is added and updated per request', async () => {
  const { state, add, update, records, legacy } = setup()
  const id = await add({ studentId: 'synthetic-student', token: 'synthetic-token' })
  assert.deepEqual(records(), [{
    id, identifier, type: 0, title: sample.title, location: { location: sample.location },
    description: sample.description, startTime: sample.startMs, endTime: sample.endMs, timeZone: 'Asia/Shanghai',
  }])
  assert.equal(await update(id, { title: '新标题', location: '' }), id)
  assert.equal(records().length, 1)
  assert.equal(records()[0].title, '新标题')
  assert.equal(records()[0].location.location, '')
  assert.equal(records()[0].identifier, identifier)
  assert.deepEqual(state.creations, [{ name: ownedName, displayName: '岱宗盒子课表（样例 · 232b97d7）', type: 'local' }])
  assert.ok(state.reads.length > 0 && state.reads.every(name => name === ownedName))
  assert.deepEqual(state.writes, [['add', ownedName], ['update', ownedName, id]])
  assert.deepEqual(legacy.records, [legacyRecord])
})

test('a repeat add is rejected and duplicate ownership markers prevent updates', async () => {
  const { state, add, update, records } = setup()
  const id = await add()
  await assert.rejects(add({ title: '不同标题' }), /重新预览/)
  const original = structuredClone(records()[0])
  records().push({ ...original, id: 880 })
  const duplicatePair = structuredClone(records())
  for (const target of [id, 880]) await assert.rejects(update(target, { title: '改名' }), /无法确认归属/)
  assert.deepEqual(records(), duplicatePair)
  assert.deepEqual(state.writes, [['add', ownedName]])
})

test('a system ID cannot update an event across account namespaces, terms, sources or UIDs', async () => {
  const { state, add, update, records } = setup()
  const first = await add()
  const second = await add({ accountNamespace: otherNamespace })
  const otherName = 'com.xjtu.toolbox.harmony.schedule.v2.' + otherNamespace
  const otherRecords = state.calendars.find(calendar => calendar.getAccount().name === otherName).records
  const before = structuredClone([records(), otherRecords])
  assert.notEqual(first, second)
  await assert.rejects(update(first, { accountNamespace: otherNamespace }), /重新预览/)
  await assert.rejects(update(second), /重新预览/)
  await assert.rejects(update(first, { term: '2026-2027-2' }), /重新预览/)
  await assert.rejects(update(first, { uid: '638c732d-6264-59f5-be86-7d3c37472761' }), /重新预览/)
  await assert.rejects(update(first, { source: 'import' }), /参数无效/)
  assert.deepEqual([records(), otherRecords], before)
  assert.deepEqual(state.writes, [['add', ownedName], ['add', otherName]])
})

test('updates never adopt legacy, missing or foreign ownership markers', async () => {
  const { state, update, seed, legacy } = setup()
  const unrelated = [
    legacyRecord,
    { id: 143, title: '无归属' },
    { id: 144, identifier: identifier.replace('/self-created/', '/external/') },
  ]
  await assert.rejects(update(legacyRecord.id), /归属无法确认/)
  assert.deepEqual(state.creations, [])
  assert.deepEqual(state.reads, [])
  const calendar = seed(ownedName, unrelated)
  for (const { id } of unrelated) await assert.rejects(update(id), /归属无法确认/)
  assert.deepEqual(calendar.records, unrelated)
  assert.deepEqual(legacy.records, [legacyRecord])
  assert.deepEqual(state.writes, [])
})

test('default, foreign type and duplicate local calendars cannot be update targets', async () => {
  const { state, seed, add, update } = setup()
  const lookalike = { id: 88, identifier }
  const wrongType = seed(ownedName, [lookalike], 'email')
  const defaultCalendar = seed('default', [lookalike])
  await assert.rejects(update(lookalike.id), /归属无法确认/)
  assert.deepEqual(state.creations, [])
  assert.deepEqual(state.reads, [])

  const id = await add()
  await assert.rejects(update(lookalike.id), /重新预览/)
  seed(ownedName)
  await assert.rejects(update(id), /归属无法确认/)
  await assert.rejects(add(), /归属无法确认/)
  assert.deepEqual(wrongType.records, [lookalike])
  assert.deepEqual(defaultCalendar.records, [lookalike])
  assert.deepEqual(state.writes, [['add', ownedName]])
})

test('invalid input, missing capability and denied permissions stop before calendar lookup', async () => {
  const { state, add, update, permission, writeOne } = setup()
  for (const fields of [
    { accountNamespace: '1234567890' }, { uid: 'old@xjtu-toolbox' },
    { term: '' }, { endMs: sample.startMs }, { startMs: Number.NaN }, { title: ' ' },
  ]) await assert.rejects(add(fields), /参数无效/)
  await assert.rejects(writeOne({ action: 'sync', key }), /参数无效/)
  for (const id of [undefined, null, -1, 0, 1.5, Infinity, '100']) {
    await assert.rejects(update(id), /参数无效/)
  }
  state.supported = false
  await assert.rejects(add(), /日历服务不可用/)
  assert.deepEqual(state.permissions, [])
  state.supported = true
  for (const denied of [read, write]) {
    state.granted = new Set([read, write].filter(value => value !== denied))
    state.denied = denied
    await assert.rejects(add(), /日历权限/)
    await assert.rejects(update(100), /日历权限/)
    assert.equal(await permission(denied === read ? 'read' : 'write'), '')
  }
  assert.deepEqual(state.permissions, [[read], [write]])
  assert.equal(state.listings, 0)
  assert.deepEqual(state.creations, [])
  assert.deepEqual(state.writes, [])
})

test('platform failures stop without retries, fallback writes or raw error details', async () => {
  const { state, add, update, records, legacy } = setup()
  for (const fault of ['list', 'create', 'wrong-calendar', 'events']) {
    state.fault = fault
    await assert.rejects(add(), error => /^日历/.test(error.message) && !error.message.includes('平台故障详情'))
    assert.deepEqual(state.writes, [])
  }

  state.fault = 'bad-id'
  await assert.rejects(add(), /结果无法确认/)
  state.fault = 'add'
  await assert.rejects(add(), /操作未完成/)
  assert.deepEqual(records(), [])

  state.fault = 'added-before-error'
  await assert.rejects(add(), /操作未完成/)
  const original = structuredClone(records()[0])
  state.fault = null
  await assert.rejects(add(), /重新预览/)
  state.fault = 'events'
  await assert.rejects(update(original.id), /操作未完成/)
  state.fault = 'update'
  await assert.rejects(update(original.id, { title: '改名' }), /操作未完成/)
  assert.deepEqual(records(), [original])
  assert.deepEqual(state.writes, [
    ['add', ownedName], ['add', ownedName], ['add', ownedName], ['update', ownedName, original.id],
  ])
  state.fault = null
  assert.equal(await update(original.id), original.id)
  assert.deepEqual(legacy.records, [legacyRecord])
})

test('read-only preview requests no write permission, touches no other calendar, and sees changes', async () => {
  const { state, add, preview, permission, records, update } = setup()
  state.granted.clear()
  assert.equal(await permission('read'), '1')
  assert.deepEqual(state.permissions, [[read]])
  assert.deepEqual(await preview(), [])
  assert.deepEqual(state.writes, [])
  assert.deepEqual(state.creations, [])
  await assert.rejects(add(), /日历权限/)
  assert.equal(await permission('write'), '1')
  const id = await add()
  assert.deepEqual(await preview(), [{ eventId: id, fields: sample }])
  records()[0].title = '系统日历刚改过'
  await assert.rejects(update(id, { title: '要覆盖的标题' }), /重新预览/)
  assert.deepEqual(state.writes, [['add', ownedName]])
})

test('backgrounding or canceling during ownership lookup stops a pending update', async () => {
  const { state, add, update, records } = setup()
  const id = await add()
  state.fault = 'leave-during-read'
  await assert.rejects(update(id), /已取消同步/)
  assert.deepEqual(state.writes, [['add', ownedName]])
  assert.equal(records()[0].title, sample.title)
})

test('a confirmed destination cannot move to another calendar or silently create a legacy replacement', async () => {
  const { state, seed, review, writeOne } = setup()
  const planned = await review()
  const existing = seed(ownedName)
  await assert.rejects(writeOne({ key, fields: sample, destination: planned.destination }), /重新预览/)
  const current = await review()
  assert.deepEqual(current.destination, { calendarId: existing.id, displayName: '岱宗盒子课表' })
  existing.displayName = '系统里更改过的日历'
  await assert.rejects(writeOne({ key, fields: sample, destination: current.destination }), /重新预览/)
  const renamed = await review()
  existing.id++
  await assert.rejects(writeOne({ key, fields: sample, destination: renamed.destination }), /重新预览/)
  assert.deepEqual(state.creations, [])
  assert.deepEqual(state.writes, [])
})

test('API 26 single event sentinel is accepted only without recurrence data', async () => {
  const { add, update, records, preview } = setup()
  const id = await add()
  records()[0].recurrenceRule = { recurrenceFrequency: -1 }
  assert.equal((await preview())[0].eventId, id)
  for (const rule of [{ recurrenceFrequency: -1, count: 2 }, { recurrenceFrequency: '-1' }, {}]) {
    records()[0].recurrenceRule = rule
    await assert.rejects(preview(), /归属无法确认/)
  }
  records()[0].recurrenceRule = { recurrenceFrequency: -1 }
  assert.equal(await update(id, { title: '确认变更' }), id)
})

test('a record changed into a recurring or all-day event cannot be updated as a single session', async () => {
  const { state, add, update, records, preview } = setup()
  const id = await add()
  records()[0].recurrenceRule = { recurrenceFrequency: 1 }
  await assert.rejects(preview(), /归属无法确认/)
  await assert.rejects(update(id), /归属无法确认/)
  delete records()[0].recurrenceRule
  records()[0].isAllDay = true
  await assert.rejects(update(id), /归属无法确认/)
  assert.deepEqual(state.writes, [['add', ownedName]])
})

test('overlapping explicit writes produce only one mutation', async () => {
  const { state, add, update } = setup()
  const first = add()
  await assert.rejects(add(), /正在进行/)
  await assert.rejects(update(100), /正在进行/)
  const id = await first
  await update(id)
  assert.deepEqual(state.writes, [['add', ownedName], ['update', ownedName, id]])
})

test('production code restricts deleteEvent to the guarded term-plan removal path', () => {
  assert.doesNotMatch(code, /\b(?:deleteEvents|deleteCalendar|clear\w*|reconcile|addEvents|editEvent|openEventEditPage)\b/)
  const deleteMatches = code.match(/\.\s*deleteEvent\s*\(/g) ?? []
  assert.equal(deleteMatches.length, 1)
  assert.doesNotMatch(code, /\b(?:calendarClear|calendarList|BEGIN:VEVENT|BEGIN:VCALENDAR)\b/)
})

test('calendarSyncAuthStatus checks read and write grants without prompting', () => {
  const { state, authStatus } = setup()
  state.granted.clear()
  assert.equal(authStatus('read'), '')
  assert.equal(authStatus('write'), '')
  state.granted.add(read)
  assert.equal(authStatus('read'), '1')
  assert.equal(authStatus('write'), '')
  state.granted.add(write)
  assert.equal(authStatus('write'), '1')
  assert.deepEqual(state.permissions, [])
  state.supported = false
  assert.equal(authStatus('read'), '')
  assert.equal(authStatus('write'), '')
})

test('full-term timetable sync supports add, idempotency, update, reminders, and owned removal without touching foreign events', async () => {
  const { state, seed, listWritable, resolveDest, readTerm, applyTermPlan, setColor, legacy } = setup()
  const other = seed('com.xjtu.toolbox.harmony.schedule.v2.' + otherNamespace, [
    { id: 500, identifier: 'dzhz/schedule/v2/timetable/' + otherNamespace + '/' + term + '/' + uid, title: '他账号课' },
  ])
  assert.deepEqual(await listWritable({ accountNamespace }), [])
  const pending = await resolveDest({ accountNamespace, newDisplayName: '岱宗盒子课表' })
  assert.deepEqual(pending, { displayName: '岱宗盒子课表', accountName: '', isAppOwned: true })
  assert.equal(await resolveDest({ accountNamespace, targetCalendarId: other.id }), null)

  const uid1 = '11111111-1111-4111-8111-111111111111'
  const uid2 = '22222222-2222-4222-8222-222222222222'
  const k1 = { source: 'timetable', accountNamespace, term, uid: uid1 }
  const k2 = { source: 'timetable', accountNamespace, term, uid: uid2 }
  const f1 = { ...sample, title: '高等数学' }
  const f2 = { ...sample, title: '大学物理', startMs: sample.startMs + 7200000, endMs: sample.endMs + 7200000 }

  // First sync creates the app-owned local calendar and adds both events with reminders.
  const first = await applyTermPlan({
    destination: pending,
    changes: [
      { key: k1, fields: f1, reminders: [15] },
      { key: k2, fields: f2, reminders: [30, 10] },
    ],
    removals: [],
  })
  assert.equal(first.created, true)
  assert.equal(first.error, undefined)
  assert.deepEqual(first.committedChanges, [uid1, uid2])
  const dest = { displayName: '岱宗盒子课表', calendarId: first.calendarId, isAppOwned: true }

  // ListWritable & resolveDest expose only the account's own calendar.
  assert.deepEqual(await listWritable({ accountNamespace }), [{ ...dest, accountName: '' }])
  assert.deepEqual(await resolveDest({ accountNamespace, targetCalendarId: dest.calendarId }), { ...dest, accountName: '' })

  // Duplicate read shows normalized reminders and excludes foreign/legacy events.
  const termRead = await readTerm({ accountNamespace, term, source: 'timetable', destination: dest, withReminders: true })
  assert.deepEqual(termRead.protectedKeys, [])
  assert.equal(termRead.entries.length, 2)
  const e1 = termRead.entries.find(e => e.key.uid === uid1).snapshots[0]
  const e2 = termRead.entries.find(e => e.key.uid === uid2).snapshots[0]
  assert.deepEqual(e1.reminders, [15])
  assert.deepEqual(e2.reminders, [10, 30])

  // Update k1 and delete k2 with verified previous snapshots.
  const f1Updated = { ...f1, location: '中二 1200' }
  const second = await applyTermPlan({
    destination: dest,
    changes: [{ key: k1, fields: f1Updated, previous: e1, reminders: [15] }],
    removals: [{ key: k2, previous: e2, destination: dest }],
  })
  assert.equal(second.created, false)
  assert.equal(second.error, undefined)
  assert.deepEqual(second.committedChanges, [uid1])
  assert.deepEqual(second.committedRemovals, [uid2])

  const after = await readTerm({ accountNamespace, term, source: 'timetable', destination: dest, withReminders: true })
  assert.equal(after.entries.length, 1)
  assert.equal(after.entries[0].snapshots[0].fields.location, '中二 1200')

  // Calendar color updates only the app-owned calendar.
  assert.equal(await setColor({ accountNamespace, color: '#3482FF' }), '1')
  const own = state.calendars.find(c => c.id === dest.calendarId)
  assert.deepEqual(own.config, { color: '#3482FF' })
  assert.equal(other.config, null)

  // Foreign & legacy calendars are completely untouched.
  assert.equal(other.records.length, 1)
  assert.deepEqual(legacy.records, [legacyRecord])
})

test('readTerm flags externally altered events as protectedKeys and applyTermPlan recovers partially on mid-batch conflict', async () => {
  const { state, seed, readTerm, applyTermPlan } = setup()
  const uid1 = '11111111-1111-4111-8111-111111111112'
  const uid2 = '22222222-2222-4222-8222-222222222223'
  const uid3 = '33333333-3333-4333-8333-333333333334'
  const k1 = { source: 'timetable', accountNamespace, term, uid: uid1 }
  const k2 = { source: 'timetable', accountNamespace, term, uid: uid2 }
  const k3 = { source: 'timetable', accountNamespace, term, uid: uid3 }
  const f1 = { ...sample, title: '课A' }
  const f2 = { ...sample, title: '课B' }
  const f3 = { ...sample, title: '课C' }
  const cal = seed(ownedName, [
    { id: 201, identifier: 'dzhz/schedule/v2/timetable/' + accountNamespace + '/' + term + '/' + uid1,
      title: f1.title, location: { location: f1.location }, description: f1.description, startTime: f1.startMs, endTime: f1.endMs },
    { id: 202, identifier: 'dzhz/schedule/v2/timetable/' + accountNamespace + '/' + term + '/' + uid2,
      title: f2.title, location: { location: f2.location }, description: f2.description, startTime: f2.startMs, endTime: f2.endMs },
    { id: 203, identifier: 'dzhz/schedule/v2/timetable/' + accountNamespace + '/' + term + '/' + uid3,
      title: f3.title, location: { location: f3.location }, description: f3.description, startTime: f3.startMs, endTime: f3.endMs,
      isAllDay: true },
    { id: 204, title: '用户自己加的日程' },
  ])
  const dest = { displayName: '岱宗盒子课表', calendarId: cal.id, isAppOwned: true }

  const termRead = await readTerm({ accountNamespace, term, source: 'timetable', destination: dest })
  assert.deepEqual(termRead.protectedKeys, [k3])
  assert.equal(termRead.entries.length, 2)

  // Externally alter k2 before batch apply: k1 update commits, k2 deletion fails safely and reports partial commit!
  cal.records.find(r => r.id === 202).title = '用户在系统里改过'
  const res = await applyTermPlan({
    destination: dest,
    changes: [{ key: k1, fields: { ...f1, title: '课A-新' }, previous: { eventId: 201, fields: f1 } }],
    removals: [{ key: k2, previous: { eventId: 202, fields: f2 }, destination: dest }],
  })
  assert.deepEqual(res.committedChanges, [uid1])
  assert.deepEqual(res.committedRemovals, [])
  assert.match(res.error ?? '', /重新预览/)
  assert.equal(cal.records.find(r => r.id === 201).title, '课A-新')
  assert.equal(cal.records.find(r => r.id === 202).title, '用户在系统里改过')
  assert.equal(cal.records.find(r => r.id === 203).isAllDay, true)
  assert.equal(cal.records.find(r => r.id === 204).title, '用户自己加的日程')

  // Rejecting non-app-owned destinations stops before touching any calendar.
  await assert.rejects(applyTermPlan({
    destination: { ...dest, isAppOwned: false },
    changes: [{ key: k1, fields: f1 }],
    removals: [],
  }), /参数无效/)

  // Revoking write permission before delete aborts safely with zero deletion.
  state.fault = 'revoke-before-delete'
  const afterRes = await applyTermPlan({
    destination: dest,
    changes: [],
    removals: [{ key: k1, previous: { eventId: 201, fields: { ...f1, title: '课A-新' } }, destination: dest }],
  })
  assert.deepEqual(afterRes.committedRemovals, [])
  assert.match(afterRes.error ?? '', /权限/)
  assert.ok(cal.records.some(r => r.id === 201))
})

test('externally altered reminders or non-core fields protect events from update and deletion', async () => {
  const { state, seed, readTerm, applyTermPlan, permission, writeOne } = setup()
  const uid1 = '11111111-1111-4111-8111-111111111113'
  const uid2 = '22222222-2222-4222-8222-222222222224'
  const uid3 = '33333333-3333-4333-8333-333333333335'
  const k1 = { source: 'timetable', accountNamespace, term, uid: uid1 }
  const k2 = { source: 'timetable', accountNamespace, term, uid: uid2 }
  const k3 = { source: 'timetable', accountNamespace, term, uid: uid3 }
  const f1 = { ...sample, title: '课1' }
  const cal = seed(ownedName, [
    { id: 301, identifier: 'dzhz/schedule/v2/timetable/' + accountNamespace + '/' + term + '/' + uid1,
      title: f1.title, location: { location: f1.location }, description: f1.description, startTime: f1.startMs, endTime: f1.endMs,
      reminderTime: [5] },
    { id: 302, identifier: 'dzhz/schedule/v2/timetable/' + accountNamespace + '/' + term + '/' + uid2,
      title: f1.title, location: { location: f1.location }, description: f1.description, startTime: f1.startMs, endTime: f1.endMs,
      reminderTime: [15] },
    { id: 303, identifier: 'dzhz/schedule/v2/timetable/' + accountNamespace + '/' + term + '/' + uid3,
      title: f1.title, location: { location: f1.location, latitude: 34.24 }, description: f1.description,
      startTime: f1.startMs, endTime: f1.endMs },
  ])
  const dest = { displayName: '岱宗盒子课表', calendarId: cal.id, isAppOwned: true }

  // Non-core field modification (location coordinates) flags k3 as protected.
  const tr = await readTerm({ accountNamespace, term, source: 'timetable', destination: dest, withReminders: true })
  assert.deepEqual(tr.protectedKeys, [k3])

  // Externally altered reminder (expected [15], actual [5]) blocks batch update.
  const updRes = await applyTermPlan({
    destination: dest,
    changes: [{ key: k1, fields: { ...f1, title: '改标题' }, previous: { eventId: 301, fields: f1, reminders: [15] } }],
    removals: [],
  })
  assert.deepEqual(updRes.committedChanges, [])
  assert.match(updRes.error ?? '', /重新预览/)
  assert.equal(cal.records.find(r => r.id === 301).title, '课1')

  // Externally altered reminder (expected [30], actual [15]) blocks batch deletion.
  const delRes = await applyTermPlan({
    destination: dest,
    changes: [],
    removals: [{ key: k2, previous: { eventId: 302, fields: f1, reminders: [30] }, destination: dest }],
  })
  assert.deepEqual(delRes.committedRemovals, [])
  assert.match(delRes.error ?? '', /重新预览/)
  assert.ok(cal.records.some(r => r.id === 302))

  // Externally altered reminder blocks writeCalendarEvent single update too (matching timetable key k1).
  await assert.rejects(writeOne({
    key: k1,
    fields: { ...f1, title: '改' },
    previous: { eventId: 301, fields: f1, reminders: [15] },
    destination: dest,
  }), /重新预览/)
  const event301 = cal.records.find(r => r.id === 301)
  assert.equal(event301.title, '课1')
  assert.deepEqual(event301.reminderTime, [5])

  // calendarSyncPermission('write') requires READ even when WRITE is already granted.
  state.granted = new Set([write])
  state.permissions.length = 0
  assert.equal(await permission('write'), '1')
  assert.deepEqual(state.permissions, [[read]])
})

test('alias display name without namespace suffix, duplicate reminders, raw reminder preservation, and read-back retry/unverified', async () => {
  const { state, seed, readTerm, applyTermPlan } = setup()
  const uid1 = '11111111-1111-4111-8111-111111111114'
  const uid2 = '22222222-2222-4222-8222-222222222225'
  const uid3 = '33333333-3333-4333-8333-333333333336'
  const k1 = { source: 'timetable', accountNamespace, term, uid: uid1 }
  const k2 = { source: 'timetable', accountNamespace, term, uid: uid2 }
  const k3 = { source: 'timetable', accountNamespace, term, uid: uid3 }
  const f1 = { ...sample, title: '课一' }
  const f2 = { ...sample, title: '课二', startMs: sample.startMs + 3600000, endMs: sample.endMs + 3600000 }
  const f3 = { ...sample, title: '课三', startMs: sample.startMs + 7200000, endMs: sample.endMs + 7200000 }

  // 1) Alias display name without namespace suffix creates calendar successfully.
  const created = await applyTermPlan({
    destination: { displayName: '岱宗盒子课表（我的）', isAppOwned: true },
    changes: [{ key: k1, fields: f1, reminders: [15] }],
    removals: [],
  })
  assert.equal(created.created, true)
  assert.equal(created.error, undefined)
  assert.deepEqual(created.committedChanges, [uid1])
  const cal = state.calendars.find(c => c.id === created.calendarId)
  assert.equal(cal.displayName, '岱宗盒子课表（我的）')
  const dest = { displayName: '岱宗盒子课表（我的）', calendarId: cal.id, isAppOwned: true }

  // Blank alias inside parens is still rejected.
  await assert.rejects(applyTermPlan({
    destination: { displayName: '岱宗盒子课表（   ）', isAppOwned: true },
    changes: [{ key: k2, fields: f2 }],
    removals: [],
  }), /参数无效/)

  // 2) Duplicate stored reminders remain unknown (reminders omitted), blocking stale update.
  cal.records.find(r => r.id === cal.records[0].id).reminderTime = [15, 15]
  const dupRead = await readTerm({ accountNamespace, term, source: 'timetable', destination: dest, withReminders: true })
  const snap1 = dupRead.entries.find(e => e.key.uid === uid1).snapshots[0]
  assert.equal(snap1.reminders, undefined)

  // Updating with no requested reminders preserves the raw duplicate reminderTime verbatim.
  const rawPreserved = await applyTermPlan({
    destination: dest,
    changes: [{ key: k1, fields: { ...f1, location: '主楼B' }, previous: { eventId: snap1.eventId, fields: f1 } }],
    removals: [],
  })
  assert.equal(rawPreserved.error, undefined)
  assert.deepEqual(rawPreserved.committedChanges, [uid1])
  assert.deepEqual(cal.records.find(r => r.id === snap1.eventId).reminderTime, [15, 15])

  // 3) Transient read-back failure after addEvent retries and commits cleanly.
  const origGetEvents = cal.getEvents.bind(cal)
  let postAddReads = 0
  let added = false
  const origAdd = cal.addEvent.bind(cal)
  cal.addEvent = async ev => { added = true; return origAdd(ev) }
  cal.getEvents = async (filter, keys) => {
    if (added && filter !== undefined && ++postAddReads === 1) throw new Error('transient read failure')
    return filter === undefined ? origGetEvents() : origGetEvents(filter, keys)
  }
  const retried = await applyTermPlan({
    destination: dest,
    changes: [{ key: k2, fields: f2, reminders: [10] }],
    removals: [],
  })
  assert.equal(retried.error, undefined)
  assert.deepEqual(retried.committedChanges, [uid2])
  assert.equal(retried.unverifiedChanges, undefined)

  // 4) Persistent read-back failure after addEvent reports UID in unverifiedChanges, NOT committedChanges.
  added = false
  cal.getEvents = async (filter, keys) => {
    if (added && filter !== undefined) throw new Error('persistent read failure')
    return filter === undefined ? origGetEvents() : origGetEvents(filter, keys)
  }
  const unverified = await applyTermPlan({
    destination: dest,
    changes: [{ key: k3, fields: f3, reminders: [5] }],
    removals: [],
  })
  assert.deepEqual(unverified.committedChanges, [])
  assert.deepEqual(unverified.unverifiedChanges, [uid3])
  assert.match(unverified.error ?? '', /无法确认/)

  // 5) Permission loss after updateEvent before read-back records UID in unverifiedChanges.
  cal.getEvents = origGetEvents
  const uid4 = '44444444-4444-4444-8444-444444444447'
  const k4 = { source: 'timetable', accountNamespace, term, uid: uid4 }
  const f4 = { ...sample, title: '课四', startMs: sample.startMs + 10800000, endMs: sample.endMs + 10800000 }
  const seeded4 = await applyTermPlan({ destination: dest, changes: [{ key: k4, fields: f4 }], removals: [] })
  assert.deepEqual(seeded4.committedChanges, [uid4])
  const id4 = cal.records.find(r => r.identifier.endsWith('/' + uid4)).id
  const origUpdate = cal.updateEvent.bind(cal)
  cal.updateEvent = async ev => {
    await origUpdate(ev)
    state.granted.delete(write)
  }
  const lostAfterUpdate = await applyTermPlan({
    destination: dest,
    changes: [{ key: k4, fields: { ...f4, title: '课四-新' }, previous: { eventId: id4, fields: f4 } }],
    removals: [],
  })
  assert.deepEqual(lostAfterUpdate.committedChanges, [])
  assert.deepEqual(lostAfterUpdate.unverifiedChanges, [uid4])
  assert.match(lostAfterUpdate.error ?? '', /权限/)
  cal.updateEvent = origUpdate
  state.granted.add(write)

  // 6) deleteEvent retries transient read-back failure and reports unverifiedRemovals on persistent failure.
  const origDelete = cal.deleteEvent.bind(cal)
  let deleted = false
  let postDeleteReads = 0
  cal.deleteEvent = async evId => { deleted = true; return origDelete(evId) }
  cal.getEvents = async (filter, keys) => {
    if (deleted && filter === undefined && ++postDeleteReads === 1) throw new Error('transient delete read failure')
    return filter === undefined ? origGetEvents() : origGetEvents(filter, keys)
  }
  const delRetried = await applyTermPlan({
    destination: dest,
    changes: [],
    removals: [{ key: k4, previous: { eventId: id4, fields: { ...f4, title: '课四-新' } }, destination: dest }],
  })
  assert.equal(delRetried.error, undefined)
  assert.deepEqual(delRetried.committedRemovals, [uid4])
  assert.equal(delRetried.unverifiedRemovals, undefined)

  // Persistent read-back failure after deleteEvent reports UID in unverifiedRemovals, NOT committedRemovals.
  const id2 = cal.records.find(r => r.identifier.endsWith('/' + uid2)).id
  deleted = false
  cal.getEvents = async (filter, keys) => {
    if (deleted && filter === undefined) throw new Error('persistent delete read failure')
    return filter === undefined ? origGetEvents() : origGetEvents(filter, keys)
  }
  const delUnverified = await applyTermPlan({
    destination: dest,
    changes: [],
    removals: [{ key: k2, previous: { eventId: id2, fields: f2 }, destination: dest }],
  })
  assert.deepEqual(delUnverified.committedRemovals, [])
  assert.deepEqual(delUnverified.unverifiedRemovals, [uid2])
  assert.match(delUnverified.error ?? '', /无法确认/)
})
