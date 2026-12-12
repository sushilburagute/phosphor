// Offline preflight. No connected device, private signing material or install required.
import { execFileSync } from 'node:child_process'
import { resolve, join } from 'node:path'
import { existsSync } from 'node:fs'
import { pathToFileURL } from 'node:url'

export function verifyUpgrade(previous, next) {
  if (previous.id !== next.id) throw Error('Different channels install separately')
  if (next.code <= previous.code) throw Error('The candidate versionCode must increase')
  if (!previous.digest || previous.digest !== next.digest) throw Error('Signing certificates differ. Preserve the old app and export a backup before migration.')
}

function metadata(path) {
  const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT
  if (!sdk || !path || !existsSync(path)) throw Error('Set ANDROID_HOME and supply previous.apk candidate.apk')
  const bin = join(sdk, 'build-tools', '35.0.0')
  const apk = resolve(path)
  const badging = execFileSync(join(bin, process.platform === 'win32' ? 'aapt.exe' : 'aapt'), ['dump', 'badging', apk], { encoding: 'utf8' })
  const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', 'java') : 'java'
  const cert = execFileSync(java, ['-jar', join(bin, 'lib', 'apksigner.jar'), 'verify', '--print-certs', apk], { encoding: 'utf8' })
  const app = /^package: name='([^']+)' versionCode='(\d+)'/m.exec(badging)
  const digests = [...cert.matchAll(/^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})/gm)]
  if (!app || digests.length !== 1) throw Error('Expected one signed APK with a readable package name and version')
  return { id: app[1], code: Number(app[2]), digest: digests[0][1] }
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  verifyUpgrade(metadata(process.argv[2]), metadata(process.argv[3]))
  console.log('Package, signing certificate and versionCode checks passed. Verify retained data on a test device.')
}
