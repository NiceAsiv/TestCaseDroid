// Run after mvn package. Stage a fresh tree so an old runtime cannot leak into a new archive.
const fs = require('node:fs')
const path = require('node:path')
const { execFileSync } = require('node:child_process')
const pkg = require('./package.json')

const target = path.resolve(__dirname, '../target')
const name = 'TestCaseDroid-' + pkg.version + '-desktop-full-win-x64'
const stage = process.env.TCD_DESKTOP_STAGE || ''
if (stage && !/^[a-zA-Z0-9-]+$/.test(stage)) throw Error('Invalid stage name')
const dest = path.join(target, stage)
const root = path.join(dest, name)
const resources = path.join(root, 'resources')
const app = path.join(resources, 'app')
module.exports = { target, root, name }

if (require.main === module) {
  if (process.platform !== 'win32' || process.arch !== 'x64') throw Error('Build on Windows x64')
  if (process.argv.includes('--archive')) {
    const archive = path.join(dest, name + '.zip')
    if (fs.existsSync(archive)) throw Error('Archive already exists: ' + archive)
    execFileSync('7z', ['a', '-tzip', '-mx=5', archive, name], { cwd: dest, stdio: 'inherit' })
    return
  }
  const jar = path.join(target, 'TestCaseDroid-' + pkg.version + '-cli-all.jar')
  fs.accessSync(jar)
  if (!process.argv.includes('--refresh')) {
    if (fs.existsSync(root))
      throw Error('Output exists; use npm run refresh for UI edits or start with a fresh Maven build')
    const jdk = process.env.DESKTOP_JDK || process.env.JAVA_HOME
    if (!jdk) throw Error('Set DESKTOP_JDK or JAVA_HOME to a Windows x64 JDK 21')
    const runtime = path.join(resources, 'runtime')
    execFileSync(process.execPath, [require.resolve('electron/install.js')], { stdio: 'inherit' })
    const electron = path.dirname(require('electron'))
    fs.cpSync(electron, root, {
      recursive: true,
      filter: (file) => path.basename(file) !== 'default_app.asar',
    })
    for (const suffix of ['.exe', '_wer.dll']) {
      fs.renameSync(path.join(root, 'electron' + suffix), path.join(root, 'TestCaseDroid' + suffix))
    }
    execFileSync(
      path.join(jdk, 'bin/jlink.exe'),
      [
        '--add-modules',
        'java.se,jdk.unsupported,jdk.charsets,jdk.zipfs,jdk.crypto.ec,jdk.localedata,jdk.management,jdk.compiler',
        '--strip-debug',
        '--no-header-files',
        '--no-man-pages',
        '--compress=zip-6',
        '--output',
        runtime,
      ],
      { stdio: 'inherit' },
    )
  }
  fs.mkdirSync(app, { recursive: true })
  fs.copyFileSync(jar, path.join(resources, 'engine.jar'))
  for (const item of ['package.json', 'preload.cjs', 'main.cjs', 'dist'])
    fs.cpSync(path.join(__dirname, item), path.join(app, item), { recursive: true })
  fs.copyFileSync('../LICENSE', path.join(root, 'LICENSE-TestCaseDroid.txt'))
  fs.copyFileSync(
    '../src/main/resources/fonts/OPPO Sans 4.0 License Notice.txt',
    path.join(root, 'LICENSE-OPPO.txt'),
  )
  for (const dep of ['vue', '@lucide/vue', '@dagrejs/dagre', '@dagrejs/graphlib']) {
    const mod = path.join('node_modules', dep)
    const license = fs.readdirSync(mod).find((f) => /^license(\.|$)/i.test(f))
    if (!license) throw Error('Missing license for ' + dep)
    fs.copyFileSync(path.join(mod, license), path.join(root, 'LICENSE-' + dep.split('/').join('-') + '.txt'))
  }
  console.log(path.join(root, 'TestCaseDroid.exe'))
}
