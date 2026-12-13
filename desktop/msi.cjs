// Generate WiX input from the staged desktop tree. No installer custom actions or online downloads.
const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const { execFileSync } = require('node:child_process')
const { target, root, name } = require('./package.cjs')
const pkg = require('./package.json')
// A lower ProductVersion on identical payload exercises MajorUpgrade on the disposable CI runner.
const fixture = process.argv.includes('--upgrade-fixture')
if (fixture && process.env.GITHUB_ACTIONS !== 'true') throw Error('CI fixture only')
const version = fixture ? '0.0.1' : pkg.version
const archive = path.join(target, 'wix314-binaries.zip')
const expected = '6ac824e1642d6f7277d0ed7ea09411a508f6116ba6fae0aa5f2c7daa2ff43d31'
const url = 'https://github.com/wixtoolset/wix3/releases/download/wix3141rtm/wix314-binaries.zip'
const hash = (data) => crypto.createHash('sha256').update(data).digest('hex')
const escape = (s) =>
  s.replaceAll('&', '&amp;').replaceAll('"', '&quot;').replaceAll('<', '&lt;').replaceAll('>', '&gt;')
const out = path.join(path.dirname(root), fixture ? 'upgrade-fixture.msi' : name + '.msi')
if (fs.existsSync(out)) throw Error('MSI already exists: ' + out)
if (!/^\d+\.\d+\.\d+$/.test(version) || process.platform !== 'win32')
  throw Error('Expected Windows and x.y.z')
if (!fs.existsSync(archive))
  execFileSync('curl.exe', ['-fLsS', '--retry', '3', '-o', archive, url], { stdio: 'inherit' })
if (hash(fs.readFileSync(archive)) !== expected) throw Error('WiX digest mismatch')
const stage = fs.mkdtempSync(path.join(target, 'msi-build-'))
// Extract the verified archive into a fresh private directory for every build.
const tools = path.join(stage, 'wix')
execFileSync('7z', ['x', '-y', archive, '-o' + tools])
const ids = []
const files = []
function tree(folder) {
  const xml = []
  for (const item of fs
    .readdirSync(folder, { withFileTypes: true })
    .sort((a, b) => a.name.localeCompare(b.name, 'en'))) {
    const src = path.join(folder, item.name)
    const rel = path.relative(root, src).replaceAll('\\', '/')
    if (item.isSymbolicLink() || /(^|\/)\.env($|\.)/.test(rel)) throw Error('Unexpected file: ' + rel)
    const key = hash(rel.toLowerCase()).slice(0, 32)
    const filename = escape(item.name)
    if (item.isDirectory()) {
      xml.push('<Directory Id="D' + key + '" Name="' + filename + '">' + tree(src) + '</Directory>')
    } else {
      const id = 'C' + key
      const file = rel === 'TestCaseDroid.exe' ? 'DesktopExe' : 'F' + key
      ids.push(id)
      files.push(rel)
      xml.push(
        '<Component Id="' +
          id +
          '" Guid="*" Win64="yes"><File Id="' +
          file +
          '" Name="' +
          filename +
          '" Source="' +
          escape(src) +
          '" KeyPath="yes"/></Component>',
      )
    }
  }
  return xml.join('\n')
}
const payload = tree(root)
for (const rel of [
  'TestCaseDroid.exe',
  'resources/runtime/bin/java.exe',
  'resources/app/dist/index.html',
  'resources/engine.jar',
  'LICENSE-OPPO.txt',
])
  if (!files.includes(rel)) throw Error('Missing payload ' + rel)

const wxs = path.join(stage, 'desktop.wxs')
const obj = path.join(stage, 'desktop.wixobj')
// Stable UpgradeCode and per-path component GUIDs allow Windows Installer to replace older builds.
fs.writeFileSync(
  wxs,
  `<?xml version="1.0" encoding="utf-8"?>
<Wix xmlns="http://schemas.microsoft.com/wix/2006/wi">
<Product Id="*" Name="TestCaseDroid" Language="1033" Manufacturer="NiceAsiv" Version="${version}" UpgradeCode="ECAB5B3E-8300-43F7-B828-06F85481F605">
<Package InstallerVersion="500" Compressed="yes" InstallScope="perMachine" />
<MajorUpgrade Schedule="afterInstallInitialize" DowngradeErrorMessage="A newer version of TestCaseDroid is installed." />
<MediaTemplate EmbedCab="yes" CompressionLevel="${fixture ? 'low' : 'high'}"/>
<Property Id="ARPNOMODIFY" Value="1"/>
<Directory Id="TARGETDIR" Name="SourceDir">
  <Directory Id="ProgramFiles64Folder">
    <Directory Id="INSTALLFOLDER" Name="TestCaseDroid">${payload}</Directory>
  </Directory>
  <Directory Id="ProgramMenuFolder">
    <Component Id="StartMenu" Guid="9C182F6E-F37A-41B9-8335-73699F5233DE" Win64="yes">
      <Shortcut Id="StudioLink" Name="TestCaseDroid" Target="[#DesktopExe]" WorkingDirectory="INSTALLFOLDER"/>
      <RegistryValue Root="HKLM" Key="Software\\NiceAsiv\\TestCaseDroid" Name="Installed" Type="integer" Value="1" KeyPath="yes"/>
    </Component>
  </Directory>
</Directory>
<Feature Id="Complete" Title="TestCaseDroid" Level="1">
  <ComponentRef Id="StartMenu"/>
  ${ids.map((id) => '<ComponentRef Id="' + id + '"/>').join('\n')}
</Feature>
</Product>
</Wix>`,
)
const runTool = (tool, args) =>
  execFileSync(path.join(tools, tool + '.exe'), ['-nologo', ...args], { cwd: stage, stdio: 'inherit' })
runTool('candle', ['-arch', 'x64', '-out', obj, wxs])
runTool('light', ['-sval', '-spdb', '-out', out, obj])
console.log(files.length + ' files · ' + out)
