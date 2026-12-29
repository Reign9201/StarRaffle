#!/usr/bin/env node
/**
 * 将 TV 端或手机端 APK 发布到 GitHub Releases，供应用内 AppUpdater 自动检查和下载升级。
 *
 * 用法示例：
 *   node scripts/publish-github-release.mjs --platform tv --apk build/tv/outputs/apk/release/tv-release.apk --notes "新增应用内升级"
 *   node scripts/publish-github-release.mjs --platform phone --apk build/phone/outputs/apk/release/phone-release.apk
 *
 * 加 `--dry-run` 可只校验版本号、命名与 SHA-256，不向 GitHub 上传。
 */
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { copyFile, mkdtemp, readFile, rm, stat } from 'node:fs/promises'
import { existsSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { tmpdir } from 'node:os'

const PLATFORMS = new Set(['tv', 'phone'])
const DEFAULT_REPO = 'Reign9201/StarRaffle'

const flags = process.argv.slice(2)
function arg(name, fallback = '') {
  const idx = flags.indexOf(name)
  if (idx < 0) return fallback
  const val = flags[idx + 1]
  if (!val || val.startsWith('--')) throw new Error(`参数 ${name} 缺少值`)
  return val
}

const platform = arg('--platform')
if (!PLATFORMS.has(platform)) throw new Error('--platform 必须为 tv 或 phone')
const apkPath = arg('--apk', arg('--artifact'))
if (!apkPath || !existsSync(apkPath)) throw new Error(`安装包不存在：${apkPath || '(未指定)'}`)

const repo = arg('--repo', DEFAULT_REPO)
const notes = arg('--notes', '')
const abi = arg('--abi', '').trim()
const dryRun = flags.includes('--dry-run')

let versionName = arg('--version-name', '')
let versionCode = Number(arg('--version-code', 'NaN'))

if (!versionName || !Number.isInteger(versionCode)) {
  const metaPath = join(dirname(apkPath), 'output-metadata.json')
  if (existsSync(metaPath)) {
    const meta = JSON.parse(await readFile(metaPath, 'utf8'))
    const el = meta.elements?.[0]
    if (!versionName) versionName = el?.versionName || ''
    if (!Number.isInteger(versionCode)) versionCode = Number(el?.versionCode)
  }
}
if (!versionName) throw new Error('未能读取版本号，请通过 --version-name 指定')

const fileBytes = await readFile(apkPath)
const sha256 = createHash('sha256').update(fileBytes).digest('hex')
const size = (await stat(apkPath)).size
const abiSuffix = abi ? `-${abi}` : ''
const assetName = `starraffle-${platform}-${versionName}${abiSuffix}.apk`
const tag = `v${versionName}`
const hiddenHashLine = `<!-- ${assetName} sha256:${sha256} -->`

const escapedAsset = assetName.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
const hashPattern = new RegExp(`^\\s*(?:<!--\\s*)?${escapedAsset}\\s+sha256:[0-9a-f]{64}(?:\\s*-->)?\\s*$`, 'i')
const stripOldHash = body => body.split('\n').filter(line => !hashPattern.test(line)).join('\n').trimEnd()

if (dryRun) {
  console.log(JSON.stringify({ dryRun: true, repo, tag, platform, versionName, versionCode, assetName, size, sha256 }, null, 2))
  process.exit(0)
}

const gh = args => execFileSync('gh', args, { stdio: ['ignore', 'inherit', 'inherit'] })
const ghOut = args => execFileSync('gh', args, { encoding: 'utf8' })

const stage = await mkdtemp(join(tmpdir(), 'starraffle-release-'))
try {
  const stagedApk = join(stage, assetName)
  await copyFile(apkPath, stagedApk)

  const releases = JSON.parse(ghOut(['api', `repos/${repo}/releases?per_page=20`]))
  const existing = releases.find(r => r.tag_name === tag)

  if (existing) {
    if (existing.draft) {
      gh(['api', '--method', 'PATCH', `repos/${repo}/releases/${existing.id}`, '-f', 'draft=false'])
    }
    const curBody = ghOut(['release', 'view', tag, '-R', repo, '--json', 'body', '--jq', '.body'])
    const kept = stripOldHash(curBody)
    gh(['release', 'edit', tag, '-R', repo, '--notes', `${kept ? `${kept}\n\n` : ''}${hiddenHashLine}`])
    gh(['release', 'upload', tag, stagedApk, '-R', repo, '--clobber'])
  } else {
    const body = notes || `星星大转盘 ${versionName}`
    gh([
      'release', 'create', tag, stagedApk,
      '-R', repo,
      '--title', `星星大转盘 ${versionName}`,
      '--notes', `${body}\n\n${hiddenHashLine}`,
    ])
  }
  console.log(`已发布 ${assetName} 到 https://github.com/${repo}/releases/tag/${tag}`)
} finally {
  await rm(stage, { recursive: true, force: true })
}
