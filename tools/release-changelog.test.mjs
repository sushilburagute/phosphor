import assert from 'node:assert/strict'
import { test } from 'node:test'
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { spawnSync } from 'node:child_process'
import { verifyUpgrade } from './check-upgrade.mjs'

test('upgrade preflight requires the same channel and signer and a newer version', () => {
  const old = { id: 'dev.sush.phosphor', code: 4, digest: 'original' }
  const next = { ...old, code: 5 }
  assert.doesNotThrow(() => verifyUpgrade(old, next))
  assert.throws(() => verifyUpgrade(old, old), /versionCode/)
  assert.throws(() => verifyUpgrade(old, { ...next, id: old.id + '.beta' }), /channels/)
  assert.throws(() => verifyUpgrade(old, { ...next, digest: 'other' }), /certificates/)
})

const script = fileURLToPath(new URL('./release-changelog.mjs', import.meta.url))

function fixture(t, bump, versionCode = 17) {
  const cwd = mkdtempSync(join(tmpdir(), 'phosphor-version-'))
  t.after(() => rmSync(cwd, { recursive: true, force: true }))
  const read = path => readFileSync(join(cwd, path), 'utf8')
  writeFileSync(join(cwd, 'version.properties'), `versionName=1.9.8\nversionCode=${versionCode}\n`)
  writeFileSync(join(cwd, 'CHANGELOG.md'), '# Changes\n\n## Unreleased\n\n### Added\n\n- Light\n\n### Fixed\n\n- Motion\n\n## 1.9.8\n\n- Older notes\n')
  const result = spawnSync(process.execPath, [script, bump], { cwd, encoding: 'utf8' })
  return { result, read }
}

for (const [bump, version] of [['patch', '1.9.9'], ['minor', '1.10.0'], ['major', '2.0.0']]) {
  test('prepare ' + bump + ' metadata without publishing', t => {
    const { result, read } = fixture(t, bump)
    assert.equal(result.status, 0, result.stderr)
    assert.equal(read('version.properties'), `versionName=${version}\nversionCode=18\n`)
    assert.equal(read('release-notes.md'), '### Added\n\n- Light\n\n### Fixed\n\n- Motion\n')
    assert.ok(read('CHANGELOG.md').includes('## Unreleased\n\n## ' + version))
    assert.ok(read('CHANGELOG.md').endsWith('- Older notes\n'))
  })
}

test('refuse an overflowing version code before writing metadata', t => {
  const { result, read } = fixture(t, 'patch', 2100000000)
  assert.notEqual(result.status, 0)
  assert.match(read('version.properties'), /versionName=1.9.8/)
})
