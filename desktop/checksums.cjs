const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const { root } = require('./package.cjs')

async function generate() {
  const installer = root + '.msi'
  const digest = crypto.createHash('sha256')
  for await (const chunk of fs.createReadStream(installer)) digest.update(chunk)
  const entry = digest.digest('hex') + '  ' + path.basename(installer)
  fs.writeFileSync(path.join(path.dirname(root), 'SHA256SUMS-msi.txt'), entry + '\n')
}
generate().catch((err) => {
  console.error(err)
  process.exitCode = 1
})
