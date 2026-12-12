import { statSync, appendFileSync } from 'node:fs'
const bytes = statSync(process.argv[2]).size
const budget = 3 * 1024 * 1024
const report = `Release APK uses ${bytes.toLocaleString('en-US')} of ${budget.toLocaleString('en-US')} bytes.\n`
console.log(report)
if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, report)
if (!bytes || bytes > budget) throw Error('Review APK size before release')
