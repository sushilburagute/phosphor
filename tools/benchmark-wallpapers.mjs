#!/usr/bin/env node
/**
 * node tools/benchmark-wallpapers.mjs --list
 * node tools/benchmark-wallpapers.mjs --serial SERIAL --run [--only orbit-ringfall] [--seconds 60]
 *
 * Use the same APK, launcher, brightness, orientation, photo and FPS cap across
 * runs. Allow the phone to cool, keep the launcher visible and the display on.
 * Prefer wireless ADB while unplugged to sample device charge. Press Enter only
 * after applying the prompted look. Restore your original look afterwards.
 *
 * All ADB commands are read-only. No installation, changes to device settings,
 * battery simulation, statistics reset or privileged test receiver. Preset names
 * are operator-confirmed. Power data includes the entire device and is too
 * coarse for app battery-life claims. Unavailable counters are recorded as null.
 */
import { execFileSync } from 'node:child_process'
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs'
import { createInterface } from 'node:readline/promises'
import { setTimeout as sleep } from 'node:timers/promises'
import { parseArgs } from 'node:util'
import { fileURLToPath } from 'node:url'

const { values } = parseArgs({ options: {
  channel: { type: 'string', default: 'stable' }, baseline: { type: 'boolean' },
  serial: { type: 'string' }, run: { type: 'boolean' }, list: { type: 'boolean' },
  only: { type: 'string' }, seconds: { type: 'string', default: '20' },
  warmup: { type: 'string', default: '30' }, layer: { type: 'string' },
} })
if (!['stable', 'debug', 'beta'].includes(values.channel)) throw Error('Choose stable, beta or debug')
const appId = 'dev.sush.phosphor' + (values.channel === 'stable' ? '' : '.' + values.channel)
const root = new URL('../', import.meta.url)
const model = readFileSync(new URL('app/src/main/java/dev/sush/phosphor/model/WallpaperModels.kt', root), 'utf8')
const catalog = [...model.matchAll(/WallpaperPreset\(\s*"([\w-]+)",\s*"[^"]+",\s*"([^"]+)"/g)]
  .map(([, id, name]) => ({ id, name })).filter(scene => !values.only || values.only === scene.id)
if (!catalog.length) throw new Error('No matching presets')
if (values.list) {
  console.table(catalog)
  process.exit(0)
}
const seconds = Number(values.seconds)
const warmup = Number(values.warmup)
if (!values.run || !values.serial || !process.stdin.isTTY ||
    !Number.isInteger(seconds) || seconds < 5 || !Number.isInteger(warmup) || warmup < 0) {
  throw new Error('Use --list or --run --serial SERIAL in an interactive terminal. Capture at least five seconds.')
}

function shell(command, optional = false) {
  try {
    return execFileSync(process.env.ADB || 'adb', ['-s', values.serial, 'shell', command],
      { encoding: 'utf8', timeout: 10000, maxBuffer: 8 * 1024 * 1024, stdio: ['ignore', 'pipe', 'pipe'] }).trim()
  } catch (error) {
    if (!optional) throw error
    return ''
  }
}
function frames(layer) {
  // --latency returns a rolling buffer. Column two is actual presentation time.
  const escaped = layer.replaceAll("'", "'\\''")
  const raw = shell("dumpsys SurfaceFlinger --latency '" + escaped + "'")
  return raw.split(/\r?\n/).map(row => /^\s*\d+\s+(\d+)\s+\d+\s*$/.exec(row)?.[1])
    .filter(value => value && value !== '0' && value !== '9223372036854775807').map(Number)
}
function battery() {
  const raw = shell('dumpsys battery', true)
  const thermal = shell('dumpsys thermalservice', true)
  const number = match => match ? Number(match[1]) : null
  return {
    chargeMicroAh: number(/Charge counter:\s*(-?\d+)/i.exec(raw)),
    voltageMv: number(/voltage:\s*(\d+)/i.exec(raw)),
    temperatureTenthsC: number(/temperature:\s*(-?\d+)/i.exec(raw)),
    level: number(/level:\s*(\d+)/i.exec(raw)),
    powered: /powered:\s*(true|false)/i.test(raw) ? /powered:\s*true/i.test(raw) : null,
    thermalStatus: number(/Thermal Status:\s*(\d+)/i.exec(thermal)),
  }
}
function cpuTicks(pid) {
  const stat = shell('cat /proc/' + pid + '/stat', true)
  // Linux fields 14 and 15 are user and kernel CPU time, after PID and comm.
  const fields = stat.slice(stat.lastIndexOf(')') + 1).trim().split(/\s+/)
  return stat.startsWith(pid + ' (') ? Number(fields[11]) + Number(fields[12]) : NaN
}
function selectLayer() {
  const layers = shell('dumpsys SurfaceFlinger --list').split(/\r?\n/)
  const candidates = layers.filter(name => values.layer ? name === values.layer :
    /Wallpaper.*(?:BBQ|BLAST)|PhosphorWallpaperService/i.test(name))
  const active = candidates.filter(name => frames(name).length > 1)
  if (active.length !== 1) {
    throw new Error('Expected one measurable wallpaper layer. Check --layer NAME and SurfaceFlinger support. Candidates ' +
      JSON.stringify(candidates))
  }
  return active[0]
}
function pidOfApp() {
  const pid = shell('pidof ' + appId)
  if (!/^\d+$/.test(pid) || !shell('dumpsys wallpaper').split('\n').some(line => line.includes(appId + '/') && line.includes('PhosphorWallpaperService'))) {
    throw new Error('Apply Phosphor and keep it visible')
  }
  return pid
}
async function sample(scene) {
  const pid = pidOfApp()
  console.log('Warming up for', warmup, 'seconds')
  await sleep(warmup * 1000)
  const layer = selectLayer()
  const before = battery()
  const startTicks = cpuTicks(pid)
  let last = Math.max(...frames(layer))
  if (!Number.isFinite(last)) throw new Error('No starting frame')
  const times = []
  const start = performance.now()
  while (performance.now() - start < seconds * 1000) {
    await sleep(750)
    const next = frames(layer).filter(time => time > last).sort((a, b) => a - b)
    if (next.length >= 127) throw new Error('Frame buffer overflow. Repeat the capture.')
    if (next.length) {
      times.push(...next)
      last = next.at(-1)
    }
  }
  const durationMs = performance.now() - start
  const ticks = cpuTicks(pid) - startTicks
  const after = battery()
  if (pid !== pidOfApp() || times.length < 3) throw new Error('Process restarted or wallpaper did not present frames')
  const intervalsMs = times.slice(1).map((time, i) => (time - times[i]) / 1e6)
  const sorted = [...intervalsMs].sort((a, b) => a - b)
  const percentile = p => sorted[Math.ceil(sorted.length * p) - 1]
  const result = {
    ...scene, layer, durationMs, sampleCount: times.length,
    presentedFps: times.length * 1000 / durationMs, p50Ms: percentile(0.5), p95Ms: percentile(0.95),
    cpuPercentOfOneCore: ticksPerSecond > 0 && ticks >= 0 ? ticks * 100000 / (ticksPerSecond * durationMs) : null,
    before, after, intervalsMs,
  }
  writeFileSync(directory + '/' + scene.id + '.json', JSON.stringify(result, null, 2))
  console.log(scene.name, result.presentedFps.toFixed(1), 'fps, p95', result.p95Ms.toFixed(1), 'ms')
}

if (shell('getprop ro.kernel.qemu') === '1' || shell('getprop ro.boot.qemu') === '1') {
  throw new Error('Select a physical device for this benchmark')
}
const ticksPerSecond = Number(shell('getconf CLK_TCK', true))
const directory = fileURLToPath(new URL('build/device-benchmarks/' + Date.now(), root))
mkdirSync(directory, { recursive: true })
const device = {
  model: shell('getprop ro.product.model'), fingerprint: shell('getprop ro.build.fingerprint'),
  resolution: shell('wm size'), brightness: shell('settings get system screen_brightness'),
  version: /versionName=(\S+)/.exec(shell('dumpsys package ' + appId))?.[1],
  appId, warmup, seconds,
}
writeFileSync(directory + '/device.json', JSON.stringify(device, null, 2))
console.log('Writing measurements to', directory)
const input = createInterface({ input: process.stdin, output: process.stdout })
try {
  if (values.baseline) {
    await input.question('Apply a static image, return home and press Enter ')
    if (shell('dumpsys wallpaper').includes('PhosphorWallpaperService')) throw Error('Phosphor is still active')
    await sleep(warmup * 1000)
    const before = battery()
    const start = performance.now()
    await sleep(seconds * 1000)
    const sample = { durationMs: performance.now() - start, before, after: battery() }
    writeFileSync(directory + '/static.json', JSON.stringify(sample, null, 2))
  }
  for (const scene of catalog) {
    const answer = await input.question('Apply ' + scene.name + ', return home and press Enter (s skip, q quit) ')
    if (answer === 'q') break
    if (answer === 's') continue
    if (answer !== '') throw new Error('Expected Enter, s or q')
    await sample(scene)
  }
} finally {
  input.close()
}
