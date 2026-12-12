const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const { root } = require('./package.cjs')

async function generate() {
  const entries = []
  for (const suffix of ['.msi', '.zip']) {
    const digest = crypto.createHash('sha256')
    for await (const chunk of fs.createReadStream(root + suffix)) digest.update(chunk)
    entries.push(digest.digest('hex') + '  ' + path.basename(root) + suffix)
  }
  fs.writeFileSync(path.join(path.dirname(root), 'SHA256SUMS.txt'), entries.join('\n') + '\n')
}
generate().catch((err) => {
  console.error(err)
  process.exitCode = 1
})
