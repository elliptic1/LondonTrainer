// Creates London Trainer's Game Center achievements and leaderboards in App Store Connect, or updates their text.
// Ids, points and titles come from Player.kt, so the app and App Store Connect can't disagree. Safe to run again.
//   ASC_KEY_ID=... ASC_ISSUER_ID=... node tools/game_center.mjs
// The key is read from ~/.appstoreconnect/private_keys/AuthKey_<id>.p8.
import crypto from 'node:crypto'
import fs from 'node:fs'
import os from 'node:os'

const APP = '6852850441'
const BUNDLE = 'com.tbse.london'
const { ASC_KEY_ID: kid, ASC_ISSUER_ID: iss } = process.env
if (!kid || !iss) throw new Error('Set ASC_KEY_ID and ASC_ISSUER_ID')
const key = fs.readFileSync(`${os.homedir()}/.appstoreconnect/private_keys/AuthKey_${kid}.p8`)
const root = new URL('..', import.meta.url)

function token() {
  const part = o => Buffer.from(JSON.stringify(o)).toString('base64url')
  const now = Math.floor(Date.now() / 1000)
  const body = `${part({ alg: 'ES256', kid, typ: 'JWT' })}.${part({ iss, iat: now, exp: now + 900, aud: 'appstoreconnect-v1' })}`
  return `${body}.${crypto.sign('sha256', Buffer.from(body), { key, dsaEncoding: 'ieee-p1363' }).toString('base64url')}`
}

async function api(method, path, data) {
  const r = await fetch(path.startsWith('http') ? path : `https://api.appstoreconnect.apple.com/v1/${path}`, {
    method,
    headers: { Authorization: `Bearer ${token()}`, 'Content-Type': 'application/json' },
    body: data && JSON.stringify({ data }),
  })
  const text = await r.text()
  if (!r.ok) throw new Error(`${method} ${path}: ${r.status} ${text.slice(0, 1200)}`)
  return text ? JSON.parse(text) : {}
}

async function list(path) {
  const out = []
  let next = `${path}${path.includes('?') ? '&' : '?'}limit=200`
  while (next) {
    const page = await api('GET', next)
    out.push(...page.data)
    next = page.links?.next
  }
  return out
}

const rel = (type, id) => ({ data: { type, id } })
const create = async (type, attributes, relationships) => (await api('POST', type, { type, attributes, relationships })).data

async function capability(type, settings) {
  const id = (await list(`bundleIds?filter[identifier]=${BUNDLE}`)).find(b => b.attributes.identifier === BUNDLE).id
  const have = (await api('GET', `bundleIds/${id}/bundleIdCapabilities`)).data
  if (have.some(c => c.attributes.capabilityType === type)) return console.log('capability on:', type)
  await create('bundleIdCapabilities', { capabilityType: type, settings }, { bundleId: rel('bundleIds', id) })
  console.log('capability enabled:', type)
}

// Localized name and description, then the image, for one achievement or leaderboard.
async function localize(kind, item, attributes, art) {
  const loc = `${kind}Localizations`
  let found = (await list(`${kind}s/${item.id}/localizations`)).find(l => l.attributes.locale === 'en-US')
  if (!found) found = await create(loc, { locale: 'en-US', ...attributes }, { [kind]: rel(`${kind}s`, item.id) })
  else if (Object.entries(attributes).some(([k, v]) => found.attributes[k] !== v)) await api('PATCH', `${loc}/${found.id}`, { type: loc, id: found.id, attributes })
  const image = await api('GET', `${loc}/${found.id}/${kind}Image`).catch(e => { if (/ 404 /.test(e.message)) return {}; throw e })
  if (image.data) return
  const bytes = fs.readFileSync(new URL(`design/gamecenter/${art}.png`, root))
  const slot = await create(`${kind}Images`, { fileName: `${art}.png`, fileSize: bytes.length }, { [`${kind}Localization`]: rel(loc, found.id) })
  for (const op of slot.attributes.uploadOperations) {
    const r = await fetch(op.url, {
      method: op.method,
      headers: Object.fromEntries(op.requestHeaders.map(h => [h.name, h.value])),
      body: bytes.subarray(op.offset, op.offset + op.length),
    })
    if (!r.ok) throw new Error(`Uploading ${art}: ${r.status}`)
  }
  await api('PATCH', `${kind}Images/${slot.id}`, { type: `${kind}Images`, id: slot.id, attributes: { uploaded: true } })
}

await capability('GAME_CENTER')
await capability('ICLOUD', [{ key: 'ICLOUD_VERSION', options: [{ key: 'XCODE_6', enabled: true }] }])

let detail = (await api('GET', `apps/${APP}/gameCenterDetail`)).data
detail ??= await create('gameCenterDetails', undefined, { app: rel('apps', APP) })
console.log('gameCenterDetail:', detail.id)

const source = fs.readFileSync(new URL('shared/src/commonMain/kotlin/com/tbse/london/Player.kt', root), 'utf8')
const enumBody = source.split('enum class Achievement(')[1].split('val gameCenterId')[0]
const achievements = [...enumBody.matchAll(/\w+\("([a-z0-9_]+)", (\d+), "([^"]+)", "([^"]+)"\)[,;]/g)]
  .map(([, id, points, title, text]) => ({ id, points: +points, title, text }))
const boards = Object.fromEntries([...source.split('object Leaderboards {')[1].split('}')[0].matchAll(/const val (\w+) = "([^"]+)"/g)].map(m => [m[1], m[2]]))
if (achievements.length !== 14 || !boards.Blitz || !boards.TotalXp) throw new Error('Could not read Player.kt')

const current = await list(`gameCenterDetails/${detail.id}/gameCenterAchievements`)
for (const a of achievements) {
  const vendorIdentifier = `${BUNDLE}.${a.id}`
  const attributes = { referenceName: a.title, points: a.points, showBeforeEarned: true, repeatable: false }
  let item = current.find(x => x.attributes.vendorIdentifier === vendorIdentifier)
  item ??= await create('gameCenterAchievements', { ...attributes, vendorIdentifier }, { gameCenterDetail: rel('gameCenterDetails', detail.id) })
  await localize('gameCenterAchievement', item, { name: a.title, beforeEarnedDescription: a.text, afterEarnedDescription: a.text }, a.id)
  console.log('achievement:', vendorIdentifier, a.points)
}

const known = await list(`gameCenterDetails/${detail.id}/gameCenterLeaderboards`)
for (const [vendorIdentifier, name, suffix, one, art] of [
  [boards.Blitz, 'Blitz Survival: best run', ' moves', ' move', 'blitz_best'],
  [boards.TotalXp, 'Total XP', ' XP', ' XP', 'total_xp'],
]) {
  let item = known.find(x => x.attributes.vendorIdentifier === vendorIdentifier)
  item ??= await create('gameCenterLeaderboards', {
    referenceName: name, vendorIdentifier, defaultFormatter: 'INTEGER', submissionType: 'BEST_SCORE', scoreSortType: 'DESC',
  }, { gameCenterDetail: rel('gameCenterDetails', detail.id) })
  await localize('gameCenterLeaderboard', item, { name, formatterSuffix: suffix, formatterSuffixSingular: one }, art)
  console.log('leaderboard:', vendorIdentifier)
}
