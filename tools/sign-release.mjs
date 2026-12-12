import { execFileSync } from 'node:child_process'
import { copyFileSync, constants, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

const invalidStore = 'Invalid signing keystore. Recreate PHOSPHOR_KEYSTORE_BASE64 from the original binary JKS or PKCS12 file. See docs/RELEASING.md.'

function storeType(bytes) {
  if (bytes.length >= 12 && bytes.readUInt32BE() === 0xfeedfeed) return 'JKS'
  // PKCS12 PFX is a sequence starting with INTEGER version 3. apksigner checks the full store.
  if (bytes[0] === 0x30) {
    const offset = 2 + (bytes[1] >= 0x80 ? bytes[1] & 0x7f : 0)
    if (bytes.subarray(offset, offset + 3).equals(Buffer.from([2, 1, 3]))) return 'PKCS12'
  }
}

function decodeStore(value) {
  // Some exports wrap an already Base64-encoded file. Accept at most two layers.
  for (let layer = 0; layer < 2; layer++) {
    const text = value.replace(/\s/g, '')
    const bytes = Buffer.from(text, 'base64')
    if (!text || bytes.toString('base64') !== text) break
    if (storeType(bytes)) return bytes
    value = bytes.toString('utf8')
  }
  throw Error(invalidStore)
}

function sign(input, output) {
  if (!input || !output) throw Error('Usage: node tools/sign-release.mjs unsigned.apk signed.apk')
  const env = process.env
  const sdk = env.ANDROID_HOME || env.ANDROID_SDK_ROOT
  if (!sdk) throw Error('Set ANDROID_HOME to the Android SDK directory.')
  for (const name of ['PHOSPHOR_KEYSTORE_PASSWORD', 'PHOSPHOR_KEY_PASSWORD', 'PHOSPHOR_KEY_ALIAS']) {
    if (!env[name]) throw Error('Missing ' + name)
  }
  const expected = env.PHOSPHOR_CERT_SHA256?.trim().replaceAll(':', '').toLowerCase()
  if (!/^[0-9a-f]{64}$/.test(expected)) throw Error('Set PHOSPHOR_CERT_SHA256 to the trusted signing certificate SHA-256 digest.')
  if (!!env.PHOSPHOR_KEYSTORE === !!env.PHOSPHOR_KEYSTORE_BASE64) {
    throw Error('Set exactly one of PHOSPHOR_KEYSTORE or PHOSPHOR_KEYSTORE_BASE64.')
  }
  const bytes = env.PHOSPHOR_KEYSTORE ? readFileSync(env.PHOSPHOR_KEYSTORE) : decodeStore(env.PHOSPHOR_KEYSTORE_BASE64)
  delete env.PHOSPHOR_KEYSTORE_BASE64
  const type = storeType(bytes)
  if (!type) throw Error(invalidStore)
  const java = env.JAVA_HOME ? join(env.JAVA_HOME, 'bin', 'java') : 'java'
  const signer = join(sdk, 'build-tools', '35.0.0', 'lib', 'apksigner.jar')
  const dir = mkdtempSync(join(tmpdir(), 'phosphor-sign-'))
  try {
    const store = env.PHOSPHOR_KEYSTORE || join(dir, 'store')
    const signed = join(dir, 'signed.apk')
    if (!env.PHOSPHOR_KEYSTORE) writeFileSync(store, bytes, { mode: 0o600 })
    try {
      execFileSync(java, ['-jar', signer, 'sign', '--ks', store, '--ks-type', type,
        '--ks-key-alias', env.PHOSPHOR_KEY_ALIAS, '--ks-pass', 'env:PHOSPHOR_KEYSTORE_PASSWORD',
        '--key-pass', 'env:PHOSPHOR_KEY_PASSWORD', '--out', signed, input], { stdio: 'pipe' })
    } catch (error) {
      const message = error.stderr?.toString() || ''
      if (/Tag number over 30|Invalid keystore format|EOFException/.test(message)) throw Error(invalidStore)
      if (message.includes('Failed to load signer')) {
        throw Error('Cannot unlock ' + type + ' signing key. Check the original keystore bytes, alias and both passwords.')
      }
      throw Error('APK signing failed. Check the input APK, Java installation and Android Build Tools 35.0.0.')
    }
    const report = execFileSync(java, ['-jar', signer, 'verify', '--print-certs', signed], { encoding: 'utf8' })
    const digests = [...report.matchAll(/^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})/gm)]
    if (digests.length !== 1 || digests[0][1] !== expected) throw Error('Signing certificate does not match PHOSPHOR_CERT_SHA256.')
    copyFileSync(signed, output, constants.COPYFILE_EXCL)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

try {
  sign(process.argv[2], process.argv[3])
} catch (error) {
  console.error(error.message)
  process.exitCode = 1
}
