import assert from 'node:assert/strict'
import { execFileSync, spawnSync } from 'node:child_process'
import { createHash, randomUUID } from 'node:crypto'
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { test } from 'node:test'

const apk = resolve('app/build/outputs/apk/release/app-release-unsigned.apk')
const keytool = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', 'keytool') : 'keytool'

for (const type of ['JKS', 'PKCS12']) {
  test('sign and verify with a disposable ' + type + ' key', t => {
    assert.ok(existsSync(apk), 'Build the unsigned APK with :app:assembleRelease first')
    const dir = mkdtempSync(join(tmpdir(), 'phosphor-test-'))
    t.after(() => rmSync(dir, { recursive: true, force: true }))
    const store = join(dir, 'fixture')
    const password = randomUUID()
    const env = {
      ...process.env, PHOSPHOR_KEY_ALIAS: 'fixture', PHOSPHOR_KEYSTORE_PASSWORD: password,
      PHOSPHOR_KEY_PASSWORD: type === 'JKS' ? randomUUID() : password,
    }
    delete env.PHOSPHOR_KEYSTORE
    delete env.PHOSPHOR_KEYSTORE_BASE64
    const options = ['-keystore', store, '-storetype', type, '-alias', 'fixture', '-storepass:env', 'PHOSPHOR_KEYSTORE_PASSWORD']
    execFileSync(keytool, ['-genkeypair', ...options, '-keypass:env', 'PHOSPHOR_KEY_PASSWORD',
      '-keyalg', 'RSA', '-keysize', '2048', '-dname', 'CN=Fixture'], { env, stdio: 'pipe' })
    const cert = execFileSync(keytool, ['-exportcert', ...options], { env, stdio: 'pipe' })
    env.PHOSPHOR_CERT_SHA256 = createHash('sha256').update(cert).digest('hex')

    function run(settings, failure) {
      const out = join(dir, randomUUID() + '.apk')
      const result = spawnSync(process.execPath, ['tools/sign-release.mjs', apk, out],
        { env: { ...env, ...settings }, encoding: 'utf8' })
      if (failure) {
        assert.equal(result.status, 1)
        assert.match(result.stderr, failure)
        assert.ok(!result.stderr.includes(password))
        assert.ok(!existsSync(out))
      } else {
        assert.equal(result.status, 0, result.stderr)
        assert.ok(existsSync(out))
      }
    }
    const encoded = readFileSync(store).toString('base64')
    run({ PHOSPHOR_KEYSTORE: store })
    run({ PHOSPHOR_KEYSTORE_BASE64: encoded.match(/.{1,76}/g).join('\r\n') })
    run({ PHOSPHOR_KEYSTORE_BASE64: Buffer.from(encoded).toString('base64') })
    run({ PHOSPHOR_KEYSTORE_BASE64: encoded, PHOSPHOR_CERT_SHA256: '0'.repeat(64) }, /certificate does not match/)
    run({ PHOSPHOR_KEYSTORE_BASE64: encoded, PHOSPHOR_KEYSTORE_PASSWORD: 'incorrect' }, /Cannot unlock/)
    run({ PHOSPHOR_KEYSTORE_BASE64: Buffer.from('???? damaged').toString('base64') }, /original binary/)
    run({ PHOSPHOR_KEYSTORE_BASE64: 'not base64!' }, /original binary/)
  })
}
