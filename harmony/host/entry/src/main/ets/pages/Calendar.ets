import { abilityAccessCtrl, common, Permissions } from '@kit.AbilityKit'
import { calendarManager as cal } from '@kit.CalendarKit'
import { pickText } from './Files'

const ACCOUNT_PREFIX = 'com.xjtu.toolbox.harmony.schedule.v2.'
const EVENT_PREFIX = 'dzhz/schedule/v2/'
const SOURCE = 'self-created'
const TIMETABLE = 'timetable'
const TERM = /^\d{4}-\d{4}-\d{1,2}$/
const ACCOUNT_NAMESPACE = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
const EVENT_UID = /^[0-9a-f]{8}-[0-9a-f]{4}-[45][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
const HEX_COLOR = /^#[0-9a-fA-F]{6}$/
const MAX_REMINDER_MINUTES = 40320
const MAX_REMINDERS = 3
let busy = false

type CalendarSourceKind = 'self-created' | 'timetable'

interface CalendarKey {
  source: CalendarSourceKind
  accountNamespace: string
  term: string
  uid: string
}

interface CalendarFields {
  title: string
  location: string
  description: string
  startMs: number
  endMs: number
}

interface CalendarSnapshot {
  eventId: number
  fields: CalendarFields
  reminders?: number[]
}

interface CalendarDestination {
  displayName: string
  calendarId?: number
  accountName?: string
  isAppOwned?: boolean
}

interface CalendarPreviewRequest {
  key: CalendarKey
  newDisplayName: string
}

interface CalendarReview {
  matches: CalendarSnapshot[]
  destination: CalendarDestination
}

interface CalendarChange {
  key: CalendarKey
  fields: CalendarFields
  previous?: CalendarSnapshot
  destination?: CalendarDestination
  reminders?: number[]
}

interface CalendarRemoval {
  key: CalendarKey
  previous: CalendarSnapshot
  destination: CalendarDestination
}

interface CalendarListRequest {
  accountNamespace?: string
}

interface CalendarResolveRequest {
  accountNamespace: string
  targetCalendarId?: number
  newDisplayName?: string
}

interface CalendarReadTermRequest {
  accountNamespace: string
  term: string
  source: CalendarSourceKind
  destination: CalendarDestination
  withReminders?: boolean
}

interface CalendarTermEntry {
  key: CalendarKey
  snapshots: CalendarSnapshot[]
}

interface CalendarTermReadResult {
  entries: CalendarTermEntry[]
  protectedKeys: CalendarKey[]
}

interface CalendarBatchPlanRequest {
  destination: CalendarDestination
  changes: CalendarChange[]
  removals: CalendarRemoval[]
}

interface CalendarBatchResult {
  calendarId: number
  created: boolean
  committedChanges: string[]
  unverifiedChanges?: string[]
  committedRemovals: string[]
  unverifiedRemovals?: string[]
  error?: string
}

interface RawEventRead {
  snapshot: CalendarSnapshot
  hasReminderTime: boolean
  rawReminderTime?: number[]
}

const READ_BACK_ATTEMPTS = 3

interface CalendarColorRequest {
  accountNamespace: string
  color: string
}

class CalendarWriteError extends Error {}

// Only the user-selected .ics file takes this path. The shared IcsImport parser
// handles external calendar formats, recurrence, exclusions and term filtering.
// The string-command entry point only supports the user-initiated file picker.
export async function calendarOperation(context: common.UIAbilityContext, op: string, _value: string,
  _body?: string): Promise<string> {
  if (op !== 'calendarPick') throw new Error('日历操作参数无效')
  if (busy) throw new Error('日历操作正在进行')
  busy = true
  try {
    const text = await pickText(context, 5 * 1024 * 1024, ['日历文件|.ics'])
    if (!text) throw new Error('日历文件为空或超过 5 MB')
    return text
  } catch (error) {
    const message = (error as Error).message ?? ''
    if (message === '文件过大') throw new Error('日历文件为空或超过 5 MB')
    if (message === '文件读取不完整') throw new Error('日历文件读取不完整')
    if (message === '文件不是文本') throw new Error('日历文件格式错误')
    if (message.startsWith('日历') || message.startsWith('已取消')) throw new Error(message)
    throw new Error('日历操作未完成，请检查权限后重试')
  } finally {
    busy = false
  }
}

const READ: Permissions = 'ohos.permission.READ_CALENDAR'
const READ_WHOLE: Permissions = 'ohos.permission.READ_WHOLE_CALENDAR'
const WRITE: Permissions = 'ohos.permission.WRITE_CALENDAR'

function granted(context: common.UIAbilityContext, permission: Permissions): boolean {
  try {
    return abilityAccessCtrl.createAtManager().checkAccessTokenSync(context.applicationInfo.accessTokenId, permission)
      === abilityAccessCtrl.GrantStatus.PERMISSION_GRANTED
  } catch (_) {
    return false
  }
}

function canRead(context: common.UIAbilityContext): boolean {
  return granted(context, READ) || granted(context, READ_WHOLE)
}

export function calendarSyncAuthStatus(context: common.UIAbilityContext, mode: string): string {
  if (mode !== 'read' && mode !== 'write') throw new CalendarWriteError('日历权限参数无效')
  if (!canIUse('SystemCapability.Applications.CalendarData')) return ''
  return (mode === 'read' ? canRead(context) : (canRead(context) && granted(context, WRITE))) ? '1' : ''
}

export async function calendarSyncPermission(context: common.UIAbilityContext, mode: string): Promise<string> {
  if (mode !== 'read' && mode !== 'write') throw new CalendarWriteError('日历权限参数无效')
  if (!canIUse('SystemCapability.Applications.CalendarData')) return ''
  if (mode === 'read' ? canRead(context) : (canRead(context) && granted(context, WRITE))) return '1'
  const needed: Permissions[] = []
  if (!canRead(context)) needed.push(READ)
  if (mode === 'write' && !granted(context, WRITE)) needed.push(WRITE)
  try {
    const result = await abilityAccessCtrl.createAtManager().requestPermissionsFromUser(context, needed)
    return result.authResults.length === needed.length &&
      result.authResults.every((status: number) => status === 0) ? '1' : ''
  } catch (_) {
    return ''
  }
}

function isAppCalendar(calendar: cal.Calendar, accountName: string): boolean {
  const account = calendar.getAccount()
  return account.type === cal.CalendarType.LOCAL && account.name === accountName
}

function isSupportedSource(source: string): boolean {
  return source === SOURCE || source === TIMETABLE
}

function validateKey(key: CalendarKey): void {
  if (!key || !isSupportedSource(key.source) ||
    typeof key.accountNamespace !== 'string' || !ACCOUNT_NAMESPACE.test(key.accountNamespace) ||
    typeof key.term !== 'string' || !TERM.test(key.term) ||
    typeof key.uid !== 'string' || !EVENT_UID.test(key.uid)) throw new CalendarWriteError('日历操作参数无效')
}

function validateFields(fields: CalendarFields): void {
  if (!fields || typeof fields.title !== 'string' || !fields.title.trim() || fields.title.length > 5000 ||
    typeof fields.location !== 'string' || fields.location.length > 5000 ||
    typeof fields.description !== 'string' || fields.description.length > 5000 ||
    [fields.title, fields.location, fields.description].some((value: string) => value.includes('\u0000')) ||
    !Number.isSafeInteger(fields.startMs) || !Number.isSafeInteger(fields.endMs) ||
    fields.endMs <= fields.startMs) throw new CalendarWriteError('日历操作参数无效')
}

function validateRemindersInput(reminders: number[] | undefined): number[] | undefined {
  if (reminders === undefined || reminders === null) return undefined
  if (!Array.isArray(reminders) || reminders.length > MAX_REMINDERS) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  const unique: Set<number> = new Set<number>()
  for (const minutes of reminders) {
    if (typeof minutes !== 'number' || !Number.isSafeInteger(minutes) ||
      minutes < 0 || minutes > MAX_REMINDER_MINUTES) {
      throw new CalendarWriteError('日历操作参数无效')
    }
    unique.add(minutes)
  }
  return Array.from(unique).sort((a: number, b: number) => a - b)
}

function normalizeReminders(raw: number[] | undefined): number[] | undefined {
  if (raw === undefined || raw === null) return []
  if (!Array.isArray(raw)) return undefined
  const seen: Set<number> = new Set<number>()
  for (const minutes of raw) {
    if (typeof minutes !== 'number' || !Number.isSafeInteger(minutes) ||
      minutes < 0 || minutes > MAX_REMINDER_MINUTES || seen.has(minutes)) {
      return undefined
    }
    seen.add(minutes)
  }
  return Array.from(seen).sort((a: number, b: number) => a - b)
}

function sameRawReminderTime(first: number[] | undefined, second: number[] | undefined): boolean {
  if (first === second) return true
  if (Array.isArray(first) && Array.isArray(second)) {
    if (first.length !== second.length) return false
    for (let i = 0; i < first.length; i++) {
      if (first[i] !== second[i]) return false
    }
    return true
  }
  if ((first === undefined && Array.isArray(second) && second.length === 0) ||
    (second === undefined && Array.isArray(first) && first.length === 0)) {
    return true
  }
  return JSON.stringify(first) === JSON.stringify(second)
}

function sameReminders(first: number[] | undefined, second: number[] | undefined): boolean {
  if (first === undefined || second === undefined) return false
  if (first.length !== second.length) return false
  for (let i = 0; i < first.length; i++) {
    if (first[i] !== second[i]) return false
  }
  return true
}

function marker(key: CalendarKey): string {
  return EVENT_PREFIX + key.source + '/' + key.accountNamespace + '/' + key.term + '/' + key.uid
}

function validDisplayName(value: string): boolean {
  return typeof value === 'string' && value.length <= 64 && !!value.trim() &&
    !/[\u0000-\u001f\u007f-\u009f]/.test(value)
}

function validNewDisplayName(_key: CalendarKey, value: string): boolean {
  if (value === '岱宗盒子课表') return true
  if (!validDisplayName(value) || !value.startsWith('岱宗盒子课表（') || !value.endsWith('）')) return false
  const inner = value.slice('岱宗盒子课表（'.length, -1)
  return !!inner.trim()
}

function displayName(calendar: cal.Calendar): string {
  const value = calendar.getAccount().displayName
  return value && validDisplayName(value) ? value : '未命名日历'
}

function sameFields(first: CalendarFields, second: CalendarFields): boolean {
  return first.title === second.title && first.location === second.location && first.description === second.description &&
    first.startMs === second.startMs && first.endMs === second.endMs
}

function checkAccess(context: common.UIAbilityContext, active: () => boolean, write: boolean): void {
  if (!active()) throw new CalendarWriteError('已取消同步')
  if (!canIUse('SystemCapability.Applications.CalendarData')) throw new CalendarWriteError('日历服务不可用，请改用 ICS 文件')
  if (!canRead(context) || (write && !granted(context, WRITE))) throw new CalendarWriteError('日历权限未授予')
}

function isAbsentRule(rule: cal.RecurrenceRule | undefined): boolean {
  return rule === undefined || ((rule.recurrenceFrequency as number) === -1 && Object.keys(rule).length === 1)
}

function snapshotFromEvent(event: cal.Event, withReminders: boolean): CalendarSnapshot | undefined {
  if (typeof event.id !== 'number' || !Number.isSafeInteger(event.id) || event.id <= 0) return undefined
  if (event.isAllDay || event.isLunar || !isAbsentRule(event.recurrenceRule)) return undefined
  if (event.type !== undefined && event.type !== cal.EventType.NORMAL) return undefined
  if (event.timeZone !== undefined && event.timeZone !== 'Asia/Shanghai') return undefined
  if (event.attendee !== undefined && event.attendee.length > 0) return undefined
  if (event.location?.latitude !== undefined || event.location?.longitude !== undefined) return undefined
  const fields: CalendarFields = {
    title: event.title ?? '', startMs: event.startTime, endMs: event.endTime,
    location: event.location?.location ?? '', description: event.description ?? '',
  }
  try {
    validateFields(fields)
  } catch (_) {
    return undefined
  }
  const snapshot: CalendarSnapshot = { eventId: event.id, fields }
  if (withReminders) {
    const reminders = normalizeReminders(event.reminderTime)
    if (reminders !== undefined) snapshot.reminders = reminders
  }
  return snapshot
}

function detailFields(withReminders: boolean): (keyof cal.Event)[] {
  const base: (keyof cal.Event)[] = ['id', 'identifier', 'type', 'title', 'startTime', 'endTime', 'location',
    'description', 'timeZone', 'isAllDay', 'isLunar', 'recurrenceRule', 'attendee']
  if (withReminders) base.push('reminderTime')
  return base
}

async function ownCalendar(manager: cal.CalendarManager, name: string): Promise<cal.Calendar | undefined> {
  const calendars = (await manager.getAllCalendars()).filter((calendar: cal.Calendar) => isAppCalendar(calendar, name))
  if (calendars.length > 1 || calendars.some((calendar: cal.Calendar) =>
    !Number.isSafeInteger(calendar.id) || calendar.id <= 0)) {
    throw new CalendarWriteError('日历归属无法确认')
  }
  return calendars[0]
}

async function readOwnedEventWithRaw(calendar: cal.Calendar, identifier: string,
  withReminders: boolean = false, ignoreUnowned: boolean = false): Promise<RawEventRead[]> {
  // API 26 rejects an explicit undefined filter. Only scan the verified app-owned calendar.
  const rows = await calendar.getEvents()
  const matches = rows.filter((stored: cal.Event) => stored.identifier === identifier)
  const badRow = ignoreUnowned
    ? matches.some((stored: cal.Event) => !Number.isSafeInteger(stored.id) || (stored.id ?? 0) <= 0)
    : rows.some((stored: cal.Event) => !stored.identifier || !Number.isSafeInteger(stored.id) || (stored.id ?? 0) <= 0)
  if (badRow) throw new CalendarWriteError('日历事件归属无法确认')
  if (matches.length === 0) return []
  if (matches.length !== 1) throw new CalendarWriteError('系统日历中有重复记录，无法确认归属')
  const id = matches[0].id as number
  // The default projection can omit real recurrence rules. Request them explicitly.
  const entries = await calendar.getEvents(cal.EventFilter.filterById([id]), detailFields(withReminders))
  if (entries.length !== 1 || entries[0].id !== id || entries[0].identifier !== identifier) {
    throw new CalendarWriteError('日历事件归属无法确认')
  }
  const event = entries[0]
  const snapshot = snapshotFromEvent(event, withReminders)
  if (!snapshot) throw new CalendarWriteError('系统日历事件归属无法确认')
  const hasReminderTime = withReminders && event.reminderTime !== undefined
  return [{ snapshot, hasReminderTime, rawReminderTime: hasReminderTime ? event.reminderTime : undefined }]
}

async function readOwnedEvent(calendar: cal.Calendar, identifier: string,
  withReminders: boolean = false, ignoreUnowned: boolean = false): Promise<CalendarSnapshot[]> {
  const rows = await readOwnedEventWithRaw(calendar, identifier, withReminders, ignoreUnowned)
  return rows.map((row: RawEventRead) => row.snapshot)
}

export async function previewCalendarEvent(context: common.UIAbilityContext, body: string,
  active: () => boolean): Promise<string> {
  try {
    const request = JSON.parse(body) as CalendarPreviewRequest
    if (!request) throw new CalendarWriteError('日历操作参数无效')
    const key = request.key
    validateKey(key)
    if (!validNewDisplayName(key, request.newDisplayName)) throw new CalendarWriteError('日历操作参数无效')
    checkAccess(context, active, false)
    const calendar = await ownCalendar(cal.getCalendarManager(context), ACCOUNT_PREFIX + key.accountNamespace)
    const rows = calendar ? await readOwnedEvent(calendar, marker(key)) : []
    checkAccess(context, active, false)
    const review: CalendarReview = {
      matches: rows,
      destination: calendar ? { calendarId: calendar.id, displayName: displayName(calendar) }
        : { displayName: request.newDisplayName },
    }
    return JSON.stringify(review)
  } catch (error) {
    if (error instanceof CalendarWriteError) throw error
    throw new CalendarWriteError('系统日历预览未完成')
  }
}

// The shared screen compares contents and obtains confirmation. The host repeats the
// ownership check before the one CalendarKit mutation and verifies the returned row.
export async function writeCalendarEvent(context: common.UIAbilityContext, body: string,
  active: () => boolean): Promise<string> {
  if (busy) throw new CalendarWriteError('日历操作正在进行')
  let request: CalendarChange
  try {
    request = JSON.parse(body) as CalendarChange
  } catch (_) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  if (!request) throw new CalendarWriteError('日历操作参数无效')
  validateKey(request.key)
  validateFields(request.fields)
  const desiredReminders = validateRemindersInput(request.reminders)
  const previous = request.previous
  const destination = request.destination
  if (!destination || destination.isAppOwned === false || !validDisplayName(destination.displayName) ||
    (destination.calendarId === undefined ? (previous || !validNewDisplayName(request.key, destination.displayName))
      : (!Number.isSafeInteger(destination.calendarId) || destination.calendarId <= 0))) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  if (previous) {
    if (!Number.isSafeInteger(previous.eventId) || previous.eventId <= 0) throw new CalendarWriteError('日历操作参数无效')
    validateFields(previous.fields)
    if (sameFields(previous.fields, request.fields) && desiredReminders === undefined) {
      throw new CalendarWriteError('日历中已经是当前内容')
    }
  }
  checkAccess(context, active, true)
  const name = ACCOUNT_PREFIX + request.key.accountNamespace
  const identifier = marker(request.key)
  busy = true
  try {
    const manager = cal.getCalendarManager(context)
    let calendar = await ownCalendar(manager, name)
    checkAccess(context, active, true)
    if (calendar?.id !== destination.calendarId || (calendar && displayName(calendar) !== destination.displayName)) {
      throw new CalendarWriteError('系统日历已变化，日历归属无法确认，请重新预览')
    }
    if (!calendar) {
      const created = await manager.createCalendar({
        name, displayName: destination.displayName, type: cal.CalendarType.LOCAL
      })
      calendar = await ownCalendar(manager, name)
      if (!calendar || calendar.id !== created.id || !isAppCalendar(created, name) ||
        displayName(calendar) !== destination.displayName) {
        throw new CalendarWriteError('日历归属无法确认')
      }
    }
    const checkPreviousReminders = previous?.reminders !== undefined
    const preserveRawReminders = previous !== undefined && desiredReminders === undefined
    const readRemindersBefore = desiredReminders !== undefined || checkPreviousReminders || preserveRawReminders
    const rawMatches = await readOwnedEventWithRaw(calendar, identifier, readRemindersBefore)
    if (previous ? (rawMatches.length !== 1 || rawMatches[0].snapshot.eventId !== previous.eventId ||
      !sameFields(rawMatches[0].snapshot.fields, previous.fields) ||
      (checkPreviousReminders && !sameReminders(rawMatches[0].snapshot.reminders, previous.reminders))) : rawMatches.length !== 0) {
      throw new CalendarWriteError('系统日历已变化，请重新预览')
    }
    const fields = request.fields
    const event: cal.Event = {
      identifier, type: cal.EventType.NORMAL, title: fields.title, location: { location: fields.location },
      description: fields.description, startTime: fields.startMs, endTime: fields.endMs, timeZone: 'Asia/Shanghai',
    }
    const preservedRawReminder = preserveRawReminders && rawMatches[0].hasReminderTime
      ? rawMatches[0].rawReminderTime : undefined
    if (desiredReminders !== undefined) {
      event.reminderTime = desiredReminders
    } else if (preserveRawReminders && rawMatches[0].hasReminderTime) {
      event.reminderTime = preservedRawReminder
    }
    checkAccess(context, active, true)
    let id: number
    if (previous) {
      id = previous.eventId
      event.id = id
      await calendar.updateEvent(event)
    } else {
      id = await calendar.addEvent(event)
    }
    checkAccess(context, active, true)
    const saved = await readOwnedEventWithRaw(calendar, identifier, desiredReminders !== undefined || preserveRawReminders)
    const verifiedCalendar = await ownCalendar(manager, name)
    checkAccess(context, active, true)
    if (verifiedCalendar?.id !== calendar.id || saved.length !== 1 || saved[0].snapshot.eventId !== id ||
      !sameFields(saved[0].snapshot.fields, fields) ||
      (desiredReminders !== undefined && !sameReminders(saved[0].snapshot.reminders, desiredReminders)) ||
      (preserveRawReminders && !sameRawReminderTime(preservedRawReminder, saved[0].rawReminderTime))) {
      throw new CalendarWriteError('系统日历结果无法确认，请重新预览')
    }
    return String(id)
  } catch (error) {
    if (error instanceof CalendarWriteError) throw error
    throw new Error('日历操作未完成，请检查权限后重试')
  } finally {
    busy = false
  }
}

export async function calendarSyncListWritable(context: common.UIAbilityContext, body: string,
  active: () => boolean): Promise<string> {
  let request: CalendarListRequest
  try {
    request = JSON.parse(body || '{}') as CalendarListRequest
  } catch (_) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  const ns = request?.accountNamespace
  if (!ns || typeof ns !== 'string' || !ACCOUNT_NAMESPACE.test(ns)) return '[]'
  checkAccess(context, active, false)
  const calendar = await ownCalendar(cal.getCalendarManager(context), ACCOUNT_PREFIX + ns)
  checkAccess(context, active, false)
  if (!calendar) return '[]'
  const result: CalendarDestination[] = [{
    displayName: displayName(calendar), calendarId: calendar.id, accountName: '', isAppOwned: true
  }]
  return JSON.stringify(result)
}

export async function calendarSyncResolveDestination(context: common.UIAbilityContext, body: string,
  active: () => boolean): Promise<string> {
  let request: CalendarResolveRequest
  try {
    request = JSON.parse(body) as CalendarResolveRequest
  } catch (_) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  if (!request || typeof request.accountNamespace !== 'string' || !ACCOUNT_NAMESPACE.test(request.accountNamespace)) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  if (request.targetCalendarId !== undefined &&
    (!Number.isSafeInteger(request.targetCalendarId) || request.targetCalendarId <= 0)) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  checkAccess(context, active, false)
  const calendar = await ownCalendar(cal.getCalendarManager(context), ACCOUNT_PREFIX + request.accountNamespace)
  checkAccess(context, active, false)
  if (request.targetCalendarId !== undefined) {
    if (!calendar || calendar.id !== request.targetCalendarId) return 'null'
    const destination: CalendarDestination = {
      displayName: displayName(calendar), calendarId: calendar.id, accountName: '', isAppOwned: true
    }
    return JSON.stringify(destination)
  }
  if (calendar) {
    const destination: CalendarDestination = {
      displayName: displayName(calendar), calendarId: calendar.id, accountName: '', isAppOwned: true
    }
    return JSON.stringify(destination)
  }
  const probeKey: CalendarKey = {
    source: TIMETABLE, accountNamespace: request.accountNamespace,
    term: '2026-2027-1', uid: '00000000-0000-4000-8000-000000000000'
  }
  const name = request.newDisplayName ?? ''
  if (!validNewDisplayName(probeKey, name)) throw new CalendarWriteError('日历操作参数无效')
  const pending: CalendarDestination = { displayName: name, accountName: '', isAppOwned: true }
  return JSON.stringify(pending)
}

export async function calendarSyncReadTerm(context: common.UIAbilityContext, body: string,
  active: () => boolean): Promise<string> {
  let request: CalendarReadTermRequest
  try {
    request = JSON.parse(body) as CalendarReadTermRequest
  } catch (_) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  if (!request || !isSupportedSource(request.source) ||
    typeof request.accountNamespace !== 'string' || !ACCOUNT_NAMESPACE.test(request.accountNamespace) ||
    typeof request.term !== 'string' || !TERM.test(request.term) ||
    !request.destination || request.destination.isAppOwned === false ||
    !validDisplayName(request.destination.displayName) ||
    typeof request.destination.calendarId !== 'number' ||
    !Number.isSafeInteger(request.destination.calendarId) || request.destination.calendarId <= 0) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  const withReminders = request.withReminders === true
  checkAccess(context, active, false)
  const name = ACCOUNT_PREFIX + request.accountNamespace
  const manager = cal.getCalendarManager(context)
  const calendar = await ownCalendar(manager, name)
  checkAccess(context, active, false)
  if (!calendar) {
    const empty: CalendarTermReadResult = { entries: [], protectedKeys: [] }
    return JSON.stringify(empty)
  }
  if (calendar.id !== request.destination.calendarId || displayName(calendar) !== request.destination.displayName) {
    throw new CalendarWriteError('系统日历已变化，日历归属无法确认，请重新预览')
  }
  // Scan ONLY the verified app-owned local calendar.
  const rows = await calendar.getEvents()
  checkAccess(context, active, false)
  const prefix = EVENT_PREFIX + request.source + '/' + request.accountNamespace + '/' + request.term + '/'
  const grouped: Map<string, number[]> = new Map<string, number[]>()
  for (const row of rows) {
    const id = row.id
    const identifier = row.identifier
    if (!identifier || !identifier.startsWith(prefix)) continue
    if (typeof id !== 'number' || !Number.isSafeInteger(id) || id <= 0) {
      throw new CalendarWriteError('日历事件归属无法确认')
    }
    const uid = identifier.slice(prefix.length)
    if (!EVENT_UID.test(uid)) continue
    const list = grouped.get(uid)
    if (list) list.push(id)
    else grouped.set(uid, [id])
  }
  const entries: CalendarTermEntry[] = []
  const protectedKeys: CalendarKey[] = []
  const projection = detailFields(withReminders)
  for (const pair of grouped.entries()) {
    const uid = pair[0]
    const ids = pair[1]
    const key: CalendarKey = {
      source: request.source, accountNamespace: request.accountNamespace, term: request.term, uid
    }
    const expectedIdentifier = marker(key)
    checkAccess(context, active, false)
    const details = await calendar.getEvents(cal.EventFilter.filterById(ids), projection)
    if (details.length !== ids.length) {
      protectedKeys.push(key)
      continue
    }
    const snapshots: CalendarSnapshot[] = []
    let compromised = false
    for (const detail of details) {
      if (detail.identifier !== expectedIdentifier || !ids.includes(detail.id as number)) {
        compromised = true
        break
      }
      const snapshot = snapshotFromEvent(detail, withReminders)
      if (!snapshot) {
        compromised = true
        break
      }
      snapshots.push(snapshot)
    }
    if (compromised) {
      protectedKeys.push(key)
    } else {
      entries.push({ key, snapshots })
    }
  }
  const verifiedCalendar = await ownCalendar(manager, name)
  checkAccess(context, active, false)
  if (!verifiedCalendar || verifiedCalendar.id !== calendar.id) {
    throw new CalendarWriteError('系统日历已变化，日历归属无法确认，请重新预览')
  }
  const result: CalendarTermReadResult = { entries, protectedKeys }
  return JSON.stringify(result)
}

export async function calendarSyncApplyTermPlan(context: common.UIAbilityContext, body: string,
  active: () => boolean): Promise<string> {
  if (busy) throw new CalendarWriteError('日历操作正在进行')
  let request: CalendarBatchPlanRequest
  try {
    request = JSON.parse(body) as CalendarBatchPlanRequest
  } catch (_) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  if (!request || !Array.isArray(request.changes) || !Array.isArray(request.removals)) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  const destination = request.destination
  if (!destination || destination.isAppOwned === false || !validDisplayName(destination.displayName) ||
    (destination.calendarId !== undefined &&
      (!Number.isSafeInteger(destination.calendarId) || destination.calendarId <= 0))) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  if (request.changes.length === 0 && request.removals.length === 0) {
    const empty: CalendarBatchResult = {
      calendarId: destination.calendarId ?? 0, created: false, committedChanges: [], committedRemovals: []
    }
    return JSON.stringify(empty)
  }
  const sampleKey = request.changes.length > 0 ? request.changes[0].key : request.removals[0].key
  validateKey(sampleKey)
  const seenUids: Set<string> = new Set<string>()
  const validatedReminders: (number[] | undefined)[] = []
  for (const change of request.changes) {
    validateKey(change.key)
    if (change.key.accountNamespace !== sampleKey.accountNamespace ||
      change.key.term !== sampleKey.term || change.key.source !== sampleKey.source ||
      seenUids.has(change.key.uid)) {
      throw new CalendarWriteError('日历操作参数无效')
    }
    seenUids.add(change.key.uid)
    validateFields(change.fields)
    validatedReminders.push(validateRemindersInput(change.reminders))
    if (change.previous) {
      if (destination.calendarId === undefined ||
        !Number.isSafeInteger(change.previous.eventId) || change.previous.eventId <= 0) {
        throw new CalendarWriteError('日历操作参数无效')
      }
      validateFields(change.previous.fields)
    }
  }
  for (const removal of request.removals) {
    validateKey(removal.key)
    if (destination.calendarId === undefined ||
      removal.key.accountNamespace !== sampleKey.accountNamespace ||
      removal.key.term !== sampleKey.term || removal.key.source !== sampleKey.source ||
      seenUids.has(removal.key.uid)) {
      throw new CalendarWriteError('日历操作参数无效')
    }
    seenUids.add(removal.key.uid)
    if (!removal.previous || !Number.isSafeInteger(removal.previous.eventId) || removal.previous.eventId <= 0) {
      throw new CalendarWriteError('日历操作参数无效')
    }
    validateFields(removal.previous.fields)
  }
  if (destination.calendarId === undefined && !validNewDisplayName(sampleKey, destination.displayName)) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  checkAccess(context, active, true)
  const name = ACCOUNT_PREFIX + sampleKey.accountNamespace
  busy = true
  try {
    const manager = cal.getCalendarManager(context)
    let calendar = await ownCalendar(manager, name)
    let created = false
    checkAccess(context, active, true)
    if (calendar?.id !== destination.calendarId || (calendar && displayName(calendar) !== destination.displayName)) {
      throw new CalendarWriteError('系统日历已变化，日历归属无法确认，请重新预览')
    }
    if (!calendar) {
      const made = await manager.createCalendar({
        name, displayName: destination.displayName, type: cal.CalendarType.LOCAL
      })
      calendar = await ownCalendar(manager, name)
      if (!calendar || calendar.id !== made.id || !isAppCalendar(made, name) ||
        displayName(calendar) !== destination.displayName) {
        throw new CalendarWriteError('日历归属无法确认')
      }
      created = true
    }
    const calendarId = calendar.id
    const committedChanges: string[] = []
    const unverifiedChanges: string[] = []
    const committedRemovals: string[] = []
    const unverifiedRemovals: string[] = []
    let errorMessage: string | undefined
    try {
      for (let i = 0; i < request.changes.length; i++) {
        const change = request.changes[i]
        const desiredReminders = validatedReminders[i]
        const identifier = marker(change.key)
        checkAccess(context, active, true)
        const previous = change.previous
        const checkPreviousReminders = previous?.reminders !== undefined
        const preserveRawReminders = previous !== undefined && desiredReminders === undefined
        const readRemindersBefore = desiredReminders !== undefined || checkPreviousReminders || preserveRawReminders
        const rawMatches = await readOwnedEventWithRaw(calendar, identifier, readRemindersBefore, true)
        if (previous ? (rawMatches.length !== 1 || rawMatches[0].snapshot.eventId !== previous.eventId ||
          !sameFields(rawMatches[0].snapshot.fields, previous.fields) ||
          (checkPreviousReminders && !sameReminders(rawMatches[0].snapshot.reminders, previous.reminders))) : rawMatches.length !== 0) {
          throw new CalendarWriteError('系统日历已变化，请重新预览')
        }
        const fields = change.fields
        const event: cal.Event = {
          identifier, type: cal.EventType.NORMAL, title: fields.title, location: { location: fields.location },
          description: fields.description, startTime: fields.startMs, endTime: fields.endMs, timeZone: 'Asia/Shanghai',
        }
        const preservedRawReminder = preserveRawReminders && rawMatches[0].hasReminderTime
          ? rawMatches[0].rawReminderTime : undefined
        if (desiredReminders !== undefined) {
          event.reminderTime = desiredReminders
        } else if (preserveRawReminders && rawMatches[0].hasReminderTime) {
          event.reminderTime = preservedRawReminder
        }
        checkAccess(context, active, true)
        let id: number
        if (previous) {
          id = previous.eventId
          event.id = id
          await calendar.updateEvent(event)
        } else {
          id = await calendar.addEvent(event)
        }
        let verified = false
        let readBackError: CalendarWriteError | undefined
        for (let attempt = 0; attempt < READ_BACK_ATTEMPTS; attempt++) {
          try {
            checkAccess(context, active, true)
            const saved = await readOwnedEventWithRaw(calendar, identifier, desiredReminders !== undefined || preserveRawReminders, true)
            const verifiedCalendar = await ownCalendar(manager, name)
            checkAccess(context, active, true)
            if (verifiedCalendar?.id === calendarId && saved.length === 1 && saved[0].snapshot.eventId === id &&
              sameFields(saved[0].snapshot.fields, fields) &&
              (desiredReminders === undefined || sameReminders(saved[0].snapshot.reminders, desiredReminders)) &&
              (!preserveRawReminders || sameRawReminderTime(preservedRawReminder, saved[0].rawReminderTime))) {
              verified = true
              break
            }
            readBackError = new CalendarWriteError('系统日历结果无法确认，请重新预览')
          } catch (error) {
            if (error instanceof CalendarWriteError &&
              (error.message === '已取消同步' || error.message.startsWith('日历权限'))) {
              unverifiedChanges.push(change.key.uid)
              throw error
            }
            readBackError = error instanceof CalendarWriteError
              ? error
              : new CalendarWriteError('系统日历结果无法确认，请重新预览')
          }
        }
        if (!verified) {
          unverifiedChanges.push(change.key.uid)
          throw readBackError ?? new CalendarWriteError('系统日历结果无法确认，请重新预览')
        }
        committedChanges.push(change.key.uid)
      }
      for (const removal of request.removals) {
        const identifier = marker(removal.key)
        const checkPreviousReminders = removal.previous.reminders !== undefined
        checkAccess(context, active, true)
        const matches = await readOwnedEvent(calendar, identifier, checkPreviousReminders, true)
        if (matches.length !== 1 || matches[0].eventId !== removal.previous.eventId ||
          !sameFields(matches[0].fields, removal.previous.fields) ||
          (checkPreviousReminders && !sameReminders(matches[0].reminders, removal.previous.reminders))) {
          throw new CalendarWriteError('系统日历已变化，请重新预览')
        }
        const verifiedBeforeDelete = await ownCalendar(manager, name)
        checkAccess(context, active, true)
        if (!verifiedBeforeDelete || verifiedBeforeDelete.id !== calendarId) {
          throw new CalendarWriteError('日历归属无法确认')
        }
        await calendar.deleteEvent(removal.previous.eventId)
        let removedVerified = false
        let removeReadBackError: CalendarWriteError | undefined
        for (let attempt = 0; attempt < READ_BACK_ATTEMPTS; attempt++) {
          try {
            checkAccess(context, active, true)
            const remaining = await readOwnedEvent(calendar, identifier, false, true)
            const verifiedAfterDelete = await ownCalendar(manager, name)
            checkAccess(context, active, true)
            if (remaining.length !== 0 || !verifiedAfterDelete || verifiedAfterDelete.id !== calendarId) {
              removeReadBackError = new CalendarWriteError('系统日历清理结果无法确认，请重新预览')
            } else {
              removedVerified = true
              break
            }
          } catch (error) {
            if (error instanceof CalendarWriteError &&
              (error.message === '已取消同步' || error.message.startsWith('日历权限'))) {
              unverifiedRemovals.push(removal.key.uid)
              throw error
            }
            removeReadBackError = error instanceof CalendarWriteError
              ? error
              : new CalendarWriteError('系统日历清理结果无法确认，请重新预览')
          }
        }
        if (!removedVerified) {
          unverifiedRemovals.push(removal.key.uid)
          throw removeReadBackError ?? new CalendarWriteError('系统日历清理结果无法确认，请重新预览')
        }
        committedRemovals.push(removal.key.uid)
      }
    } catch (error) {
      errorMessage = error instanceof CalendarWriteError
        ? error.message
        : '日历操作未完成，请检查权限后重试'
    }
    const result: CalendarBatchResult = { calendarId, created, committedChanges, committedRemovals }
    if (unverifiedChanges.length > 0) result.unverifiedChanges = unverifiedChanges
    if (unverifiedRemovals.length > 0) result.unverifiedRemovals = unverifiedRemovals
    if (errorMessage !== undefined) result.error = errorMessage
    return JSON.stringify(result)
  } catch (error) {
    if (error instanceof CalendarWriteError) throw error
    throw new Error('日历操作未完成，请检查权限后重试')
  } finally {
    busy = false
  }
}

export async function calendarSyncSetColor(context: common.UIAbilityContext, body: string,
  active: () => boolean): Promise<string> {
  if (busy) throw new CalendarWriteError('日历操作正在进行')
  let request: CalendarColorRequest
  try {
    request = JSON.parse(body) as CalendarColorRequest
  } catch (_) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  if (!request || typeof request.accountNamespace !== 'string' || !ACCOUNT_NAMESPACE.test(request.accountNamespace) ||
    typeof request.color !== 'string' || !HEX_COLOR.test(request.color)) {
    throw new CalendarWriteError('日历操作参数无效')
  }
  checkAccess(context, active, true)
  busy = true
  try {
    const calendar = await ownCalendar(cal.getCalendarManager(context), ACCOUNT_PREFIX + request.accountNamespace)
    checkAccess(context, active, true)
    if (!calendar) return ''
    await calendar.setConfig({ color: request.color })
    return '1'
  } catch (error) {
    if (error instanceof CalendarWriteError) throw error
    throw new Error('日历操作未完成，请检查权限后重试')
  } finally {
    busy = false
  }
}
