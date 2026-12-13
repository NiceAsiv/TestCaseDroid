const { app, BrowserWindow, ipcMain, dialog } = require('electron')
const { spawn } = require('node:child_process')
const { createInterface } = require('node:readline')
const path = require('node:path')
const fs = require('node:fs/promises')
const { pathToFileURL } = require('node:url')

const page = pathToFileURL(path.join(__dirname, 'dist/index.html')).href
const operations = new Set([
  'init',
  'benchmark',
  'advisory',
  'reviewCase',
  'scan',
  'cg',
  'project',
  'cfg',
  'blocks',
  'icfg',
  'flow',
  'reach',
  'report',
  'preview',
  'review',
])
let win, worker, pending, chosen
const attachments = new Map()

function interrupt(error = '分析已中止，请重新打开工作区') {
  const child = worker
  worker = undefined
  if (child && ['review', 'reviewCase'].includes(pending?.op)) child.stdin.end()
  else if (child) child.kill()
  if (pending) pending.reject(new Error(error))
  pending = undefined
}

function launch() {
  const root = process.resourcesPath
  const sourceRun = !app.isPackaged && process.argv.includes('--tcd-source-test')
  const localTarget = path.resolve(__dirname, '../target')
  const child = spawn(
    sourceRun ? 'java' : path.join(root, 'runtime/bin/java.exe'),
    [
      '-Dfile.encoding=UTF-8',
      '-Djava.net.useSystemProxies=true',
      '-Djava.awt.headless=true',
      '-Xms32m',
      '-Xmx2g',
      '-cp',
      sourceRun
        ? [path.join(localTarget, 'classes'), path.join(localTarget, 'lib', '*')].join(path.delimiter)
        : path.join(root, 'engine.jar'),
      'TestCaseDroid.visualization.DesktopBridge',
    ],
    { windowsHide: true, cwd: app.getPath('userData') },
  )
  worker = child
  const failed = () => {
    if (child === worker) interrupt('Java 引擎已退出，请检查运行时并重新打开工作区')
  }
  child.on('error', failed)
  child.on('exit', failed)
  child.stdin.on('error', failed)
  child.stderr.resume()
  createInterface({ input: child.stdout }).on('line', (line) => {
    if (child !== worker || !pending) return
    try {
      const reply = JSON.parse(line)
      if (reply.error !== undefined) pending.reject(new Error(reply.error))
      else {
        if (pending.op === 'init') reply.data.runtime = sourceRun ? '本机' : '内置'
        pending.resolve(reply.data)
      }
      pending = undefined
    } catch {
      interrupt('无法解析分析结果，请重新打开工作区')
    }
  })
}

function request(params) {
  if (pending) throw new Error('上一项任务尚未完成')
  if (!params || !operations.has(params.op)) throw new Error('未知操作')
  const {
    op,
    source,
    target,
    condition,
    line,
    level,
    mode,
    algorithm,
    depth,
    paths,
    constructors,
    libraries,
    exceptions,
    index,
    revision,
    model,
    detail,
  } = params
  const q = {
    op,
    source,
    target,
    condition,
    line,
    level,
    mode,
    algorithm,
    depth,
    paths,
    constructors,
    libraries,
    exceptions,
    index,
    revision,
    model,
    detail,
  }
  if (op === 'scan' && !params.example) {
    if (!chosen) throw new Error('请先选择项目')
    q.path = chosen
  }
  if (op === 'advisory') {
    q.cve = params.cve
    q.useQuery = params.useQuery === true
    for (const kind of ['caseSbom', 'advisoryFile']) {
      if (!params[kind]) continue
      if (!attachments.has(kind)) throw new Error('请重新选择文件')
      q[kind === 'caseSbom' ? 'sbom' : kind] = attachments.get(kind)
    }
  }
  if (op === 'reach') {
    q.cve = params.cve
    q.runtimeDependent = params.runtimeDependent === true
    for (const kind of ['sbom', 'jacoco', 'invocation']) {
      if (!params[kind]) continue
      if (!attachments.has(kind)) throw new Error('请重新选择证据文件')
      q[kind] = attachments.get(kind)
    }
  }
  const payload = JSON.stringify(q)
  if (payload.length > 65536) throw new Error('请求参数过长')
  if (!worker) launch()
  return new Promise((resolve, reject) => {
    pending = { resolve, reject, op }
    worker.stdin.write(payload + '\n')
  })
}

function listen(channel, handler) {
  ipcMain.handle(channel, (event, ...args) => {
    if (event.senderFrame !== win.webContents.mainFrame || event.senderFrame.url !== page)
      throw new Error('Invalid request origin')
    return handler(...args)
  })
}

app.whenReady().then(async () => {
  win = new BrowserWindow({
    width: 1500,
    height: 960,
    minWidth: 1060,
    minHeight: 690,
    backgroundColor: '#1e1f22',
    autoHideMenuBar: true,
    titleBarStyle: 'hidden',
    titleBarOverlay: { color: '#2b2d30', symbolColor: '#dfe1e5', height: 46 },
    webPreferences: {
      spellcheck: false,
      preload: path.join(__dirname, 'preload.cjs'),
      sandbox: true,
      nodeIntegration: false,
      contextIsolation: true,
    },
  })
  win.removeMenu()
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }))
  win.webContents.on('will-navigate', (e) => e.preventDefault())
  win.webContents.session.setPermissionRequestHandler((_wc, _permission, cb) => cb(false))
  listen('open', async (kind) => {
    if (
      kind === 'jacoco' ||
      kind === 'sbom' ||
      kind === 'invocation' ||
      kind === 'advisoryFile' ||
      kind === 'caseSbom'
    ) {
      const filters =
        kind === 'jacoco'
          ? [{ name: 'JaCoCo XML', extensions: ['xml'] }]
          : [
              {
                name:
                  kind === 'sbom' || kind === 'caseSbom'
                    ? 'CycloneDX JSON'
                    : kind === 'advisoryFile'
                      ? 'GitHub Advisory JSON'
                      : 'Invocation JSON',
                extensions: ['json'],
              },
            ]
      const pick = await dialog.showOpenDialog(win, { properties: ['openFile'], filters })
      if (pick.canceled) return
      const file = pick.filePaths[0]
      attachments.set(kind, file)
      return path.basename(file)
    }
    if (!['jar', 'dir'].includes(kind)) throw new Error('未知文件类型')
    const value = await dialog.showOpenDialog(
      win,
      kind === 'jar'
        ? { properties: ['openFile'], filters: [{ name: 'Java archive', extensions: ['jar'] }] }
        : { properties: ['openDirectory'] },
    )
    if (value.canceled) return
    chosen = value.filePaths[0]
    return chosen
  })
  listen('stop', () => interrupt())
  listen('query', request)
  listen('save', async (format, data) => {
    if (!['json', 'md', 'svg'].includes(format) || typeof data !== 'string') throw new Error('无效文件格式')
    const file = await dialog.showSaveDialog(win, {
      defaultPath: 'TestCaseDroid.' + format,
      filters: [{ name: format.toUpperCase(), extensions: [format] }],
    })
    if (
      !file.canceled &&
      [chosen, ...attachments.values()].some((p) => p?.toLowerCase() === file.filePath.toLowerCase())
    )
      throw new Error('导出文件不能覆盖输入文件')
    if (!file.canceled && file.filePath.toLowerCase().endsWith('.' + format)) {
      await fs.writeFile(file.filePath, data, 'utf8')
      return true
    }
    return false
  })
  await win.loadURL(page)
})

app.on('window-all-closed', () => app.quit())
app.on('before-quit', () => interrupt())
