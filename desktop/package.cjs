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
const locales = new Set(['en-US.pak', 'zh-CN.pak', 'zh-TW.pak'])
module.exports = { target, root, name }

if (require.main === module) {
  if (process.platform !== 'win32' || process.arch !== 'x64') throw Error('Build on Windows x64')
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
      filter(file) {
        if (path.dirname(file) === path.join(electron, 'locales')) return locales.has(path.basename(file))
        return path.basename(file) !== 'default_app.asar'
      },
    })
    for (const suffix of ['.exe', '_wer.dll']) {
      fs.renameSync(path.join(root, 'electron' + suffix), path.join(root, 'TestCaseDroid' + suffix))
    }
    execFileSync(
      path.join(jdk, 'bin/jlink.exe'),
      [
        '--add-modules',
        // jdeps on target/classes + lib/*, plus dynamic providers for Soot, TLS and encodings.
        // java.desktop is still used transitively by JSON libraries (JavaBeans).
        'java.compiler,java.desktop,java.sql,java.management,java.naming,jdk.unsupported,jdk.charsets,jdk.zipfs,jdk.crypto.ec,jdk.localedata',
        '--include-locales=en,zh',
        '--strip-debug',
        '--no-header-files',
        '--no-man-pages',
        '--compress=zip-9',
        '--output',
        runtime,
      ],
      { stdio: 'inherit' },
    )
  }
  const languages = fs.readdirSync(path.join(root, 'locales'))
  if (languages.length !== locales.size || languages.some((file) => !locales.has(file)))
    throw Error('Unexpected Electron locales. Use a fresh staging directory instead of --refresh.')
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
