// Regression test against the packaged renderer with no system Java or Node on PATH.
const { _electron } = require('playwright-core')
const { root, target } = require('./package.cjs')
const path = require('node:path')
const fs = require('node:fs')
const { execFileSync } = require('node:child_process')
const assert = require('node:assert/strict')

async function smoke() {
  // Older jar.exe launchers decode non-ASCII arguments using the system code page.
  const fixtureDir = fs.mkdtempSync(path.join(target, 'jar-'))
  const fixture = path.join(fixtureDir, '调用图 样例.jar')
  execFileSync('jar', ['cf', 'test.jar', '-C', '../classes', 'TestCaseDroid/test/callgraph'], {
    cwd: fixtureDir,
  })
  fs.renameSync(path.join(fixtureDir, 'test.jar'), fixture)
  const env = { ...process.env }
  for (const k of Object.keys(env)) if (/^(path|java_home|jdk_home|desktop_jdk)$/i.test(k)) delete env[k]
  env.Path = path.join(env.SystemRoot || 'C:\\Windows', 'System32')
  const sourceRun = process.argv.includes('--source')
  if (process.env.TCD_SOLR_JAR && path.basename(process.env.TCD_SOLR_JAR) !== 'solr-core-8.11.1.jar')
    throw Error('TCD_SOLR_JAR must point to solr-core-8.11.1.jar for this offline comparison')
  const profile = '--user-data-dir=' + fs.mkdtempSync(path.join(target, 'test-profile-'))
  const app = await _electron.launch(sourceRun ? {
    executablePath: require('electron'),
    env: { ...process.env },
    args: [__dirname, '--tcd-source-test', profile],
  } : {
    executablePath: path.join(process.env.TCD_TEST_DESKTOP || root, 'TestCaseDroid.exe'),
    env,
    args: [profile],
  })
  try {
    const page = await app.firstWindow()
    page.setDefaultTimeout(60000)
    const problems = []
    page.on('pageerror', (e) => problems.push(e.message))
    page.on('console', (m) => {
      if (m.type() === 'error') console.error(m.text())
    })
    const click = (name) => page.getByRole('button', { name, exact: true }).first().click()
    const ready = async (selector) => {
      await page
        .locator(selector + ', .error')
        .first()
        .waitFor()
      if (await page.locator('.error').count()) throw Error(await page.locator('.error').innerText())
    }
    const capture = (name) => page.screenshot({ path: path.join(target, name + '.png'), scale: 'css' })
    try {
      await ready('.node')
      assert.equal(await page.evaluate(async () => {
        await document.fonts.ready
        return Array.from(document.fonts).some((f) => f.family === 'Oppo' && f.status === 'loaded')
      }), true, 'Expected the bundled OPPO font to load')
      assert.equal(await page.locator('.node').count(), 6)
      console.log(await page.locator('footer').innerText())
      await capture('desktop-full')
      await click('评测')
      await click('运行评测')
      await ready('.benchmark tbody tr')
      const rows = page.locator('.benchmark tbody tr')
      assert.equal(await rows.count(), 7)
      await page.getByText('安装自检通过', { exact: true }).waitFor()
      await page.getByRole('button', { name: /EvidenceBench/ }).click()
      assert.equal(await rows.count(), 285)
      const filter = page.getByPlaceholder('筛选用例、预期或实际结果')
      assert.ok((await filter.boundingBox()).width >= 200)
      await capture('desktop-benchmark')
      await page.getByRole('button', { name: /JCG/ }).click()
      assert.equal(await rows.count(), 73)
      await page.getByLabel('仅未命中或未评分').check()
      assert.equal(await rows.count(), 20)
      assert.equal(await rows.getByText('未评分', { exact: true }).count(), 3)
      await capture('desktop-jcg')
      await filter.fill('动态代理')
      assert.equal(await rows.count(), 1)
      await filter.fill('DYNAMIC_PROXY')
      assert.equal(await rows.count(), 1)
      await page.getByRole('button', { name: /AgentBench/ }).click()
      assert.equal(await rows.count(), 12)
      await filter.fill('fixedLabel')
      assert.equal(await rows.count(), 1)
      await page.getByLabel('仅失败').check()
      assert.equal(await rows.count(), 0)
      await click('关系图')
      await ready('.node')
      await page.getByLabel('调用图粒度').selectOption('CLASS')
      await page.waitForFunction(() => document.querySelectorAll('.node').length === 1)
      await page.getByLabel('调用图粒度').selectOption('METHOD')
      await page.waitForFunction(() => document.querySelectorAll('.node').length === 6)
      await click('可达性')
      await click('搜索路径')
      await ready('.row')
      assert.equal(await page.locator('.row').count(), 3)
      assert.match(await page.locator('.triage').innerText(), /无需调用模型/)
      await page.locator('.row').nth(1).click()
      await click('图中定位')
      await ready('.node')
      assert.equal(await page.locator('.node g').count(), 4)
      await capture('desktop-path')
      await click('报告')
      await click('生成报告')
      await ready('pre')
      await click('JSON')
      assert.match(await page.locator('pre').innerText(), /testcasedroid.callgraph/)
      await click('数据流')
      await click('分析数据流')
      await ready('tbody tr')
      await page.getByLabel('内置示例').selectOption('1')
      await ready('.row')
      assert.equal(await page.locator('.row').count(), 2)
      await page.locator('.row').nth(1).click()
      await capture('desktop-reach')
      await click('复核证据')
      await ready('pre')
      const evidence = JSON.parse(await page.locator('pre').first().innerText())
      assert.equal(evidence.selectedPath, 2)
      assert.deepEqual(evidence.argumentOrigins, ['ENTRY_PARAMETER[0]'])
      await capture('desktop-review')
      await page.locator('.pair select').selectOption('RTA')
      assert.equal(await page.locator('pre').count(), 0)
      await page.getByLabel('内置示例').selectOption('4')
      await ready('.node')
      await click('基本块 CFG')
      await page.locator('.tools .active').filter({ hasText: '基本块 CFG' }).waitFor()
      await click('ICFG')
      await page.locator('.tools .active').filter({ hasText: 'ICFG' }).waitFor()
      await ready('.node')
      await page.getByLabel('内置示例').selectOption('3')
      await page.getByTitle('切换主题').click()
      await page.locator('.studio.light .node').first().waitFor()
      await capture('desktop-light')
      // Only the native file picker is stubbed. The worker must load this JAR from disk.
      await app.evaluate(({ dialog }, file) => {
        dialog.showOpenDialog = async () => ({
          canceled: false,
          filePaths: [file],
        })
      }, fixture)
      await click('打开 JAR')
      await ready('.tree strong[title$="调用图 样例.jar"]')
      await page.locator('.search input').fill('diamondEntry')
      await page.locator('.tree .method').first().click()
      await click('构建关系图')
      await ready('.node')
      assert.equal(await page.locator('.node').count(), 6)
      await page.getByLabel('调用图粒度').selectOption('CALL_SITE')
      await page.waitForFunction(() => document.querySelectorAll('.node').length === 13)
      // Optional integration against the pinned, compiled Juliet subset. No fixture code runs.
      if (process.env.TCD_JULIET_JAR) {
        const jar = path.resolve(process.env.TCD_JULIET_JAR)
        await app.evaluate(({ dialog }, file) => {
          dialog.showOpenDialog = async () => ({
            canceled: false,
            filePaths: [file],
          })
        }, jar)
        await click('打开 JAR')
        await ready('.tree strong[title$="' + path.basename(jar) + '"]')
        await click('可达性')
        await page.locator('.search input').fill('__String_41:')
        const method = (name) => page.locator('.method[title$="__String_41: void ' + name + '>"]')
        const site = page.getByLabel('已知条件')
        const line = page.getByLabel('目标行号')
        const check = async (n, expected) => {
          await line.fill(String(n))
          assert.equal(await page.locator('.site-check').count(), 0)
          await click('搜索路径')
          await ready('.site-check')
          assert.equal(await page.locator('.site-status').getAttribute('title'), expected)
        }
        const choose = async (entry) => {
          await method(entry + '()').click()
          await page.locator('.config label').filter({ hasText: '目标方法' }).locator('button').click()
          await method(entry + 'Sink(java.lang.String)').click()
          assert.equal(await site.inputValue(), '')
          await site.selectOption('NULL')
          assert.equal(await page.getByRole('button', { name: '搜索路径', exact: true }).isDisabled(), true)
        }
        await choose('bad')
        await check(1, 'INCONCLUSIVE')
        await check(28, 'MATCH')
        const badge = page.locator('.site-check b')
        assert.equal(await badge.evaluate((b) => b.scrollHeight <= b.clientHeight), true)
        await capture('desktop-juliet')
        await page.getByTitle('切换主题').click()
        await choose('goodB2G')
        await check(73, 'EXCLUDED_ON_PATHS')
        assert.equal(await page.locator('.site-check').getAttribute('title'), 'BRANCH_EXCLUDES_LINE')
        await capture('desktop-guard')
        await page.locator('.search input').fill('__int_zero_divide_71')
        await page.locator('.method[title$="__int_zero_divide_71a: void bad()>"]').click()
        await page.locator('.config label').filter({ hasText: '目标方法' }).locator('button').click()
        await page.locator('.method[title$="__int_zero_divide_71b: void badSink(java.lang.Object)>"]').click()
        await site.selectOption('ZERO')
        await check(31, 'MATCH')
        assert.equal(await page.locator('.site-check').getAttribute('title'), 'ZERO')
        console.log('Juliet integration passed')
      }
      if (process.env.TCD_REVIEW_JAR) {
        const jar = path.resolve(process.env.TCD_REVIEW_JAR)
        const demo = path.resolve(__dirname, '../benchmarks/review')
        const select = async (file) =>
          app.evaluate(({ dialog }, file) => {
            dialog.showOpenDialog = async () => ({
              canceled: false,
              filePaths: [file],
            })
          }, file)
        await select(jar)
        await click('打开 JAR')
        await ready('.tree strong[title$="ratio-demo.jar"]')
        await click('可达性')
        await page.locator('.search input').fill('RatioDemo')
        await page.locator('.method[title$=": int skipped()>"]').click()
        await page.locator('.config label').filter({ hasText: '目标方法' }).locator('button').click()
        await page.locator('.method[title$=": int ratio(int,boolean)>"]').click()
        await page.getByLabel('已知条件').selectOption('ZERO')
        await page.getByLabel('目标行号').fill('14')
        await select(path.join(demo, 'inventory.cdx.json'))
        await click('选择 SBOM')
        await page.getByLabel('依赖运行时绑定').check()
        await select(path.join(demo, 'skipped.xml'))
        await click('选择 JaCoCo XML')
        await click('搜索路径')
        await ready('.review-strip')
        const strip = page.locator('.review-strip')
        assert.match(await strip.innerText(), /仅坐标一致/)
        assert.match(await strip.innerText(), /方法有覆盖/)
        assert.match(await strip.innerText(), /未观察到覆盖/)
        await capture('desktop-evidence')
        assert.match(await page.locator('.triage.pending').innerText(), /运行时绑定待核对/)
        await capture('desktop-triage')
        await click('复核证据')
        await ready('pre')
        assert.doesNotMatch(await page.locator('pre').first().innerText(), /reviewEvidence|ratio-demo|Sha256/)
        const preview = JSON.parse(await page.locator('pre').first().innerText())
        assert.deepEqual(preview.investigation.gaps, ['DYNAMIC_DISPATCH', 'COMPONENT_IDENTITY'])
        assert.equal(preview.investigation.lineCoverage, 'LINE_NOT_OBSERVED')
        await click('可达性')
        await click('移除 JaCoCo')
        assert.equal(await page.locator('.triage').count(), 0)
        await page.getByLabel('依赖运行时绑定').uncheck()
        assert.equal(await strip.count(), 0)
        await page.locator('.method[title$=": int normal()>"]').click()
        await select(path.join(demo, 'normal.xml'))
        await click('选择 JaCoCo XML')
        const stackFile = path.join(fixtureDir, 'invocation.json')
        const hash = require('node:crypto').createHash('sha256').update(fs.readFileSync(jar)).digest('hex')
        fs.writeFileSync(
          stackFile,
          JSON.stringify({
            schema: 'testcasedroid.invocation/1',
            jarSha256: hash,
            methods: ['<example.RatioDemo: int normal()>', '<example.RatioDemo: int ratio(int,boolean)>'],
          }),
        )
        await select(stackFile)
        await click('选择调用记录')
        await page.getByLabel('依赖运行时绑定').check()
        await click('搜索路径')
        await ready('.review-strip')
        assert.match(await strip.innerText(), /有指令覆盖/)
        assert.match(await strip.innerText(), /与静态路径一致/)
        assert.doesNotMatch(await page.locator('.triage').innerText(), /运行时绑定待核对/)
        await capture('desktop-invocation')
        await click('复核证据')
        await ready('pre')
        const json = await page.locator('pre').first().innerText()
        assert.equal(JSON.parse(json).investigation.invocation, 'CHAIN_MATCH')
        assert.equal(json.includes(hash), false)
        assert.equal(json.includes('invocation.json'), false)
        await click('CVE 复核')
        await page.getByLabel('CVE 复核编号').fill('CVE-2099-0001')
        await select(path.join(demo, 'advisory-fixture.json'))
        await click('离线公告')
        await select(path.join(demo, 'downstream.cdx.json'))
        await click('下游 SBOM')
        await click('离线对照')
        await ready('.cases article')
        const panel = page.locator('.cases')
        assert.match(await panel.innerText(), /未关联下游查询/)
        await click('静态可达性')
        await click('搜索路径')
        await ready('.review-strip')
        await click('CVE 复核')
        await click('离线对照')
        await ready('.cases article')
        assert.match(await panel.innerText(), /完整签名一致/)
        await capture('desktop-case')
        await page.getByLabel('CVE 复核编号').fill('CVE-2099-0002')
        assert.equal(await panel.locator('article').count(), 0)
        console.log('Review evidence integration passed')
      }
      // Optional public comparison release. Check only ordinary timestamp access, never execute the JAR.
      if (process.env.TCD_SOLR_JAR) {
        page.setDefaultTimeout(180000)
        const jar = path.resolve(process.env.TCD_SOLR_JAR)
        const demo = path.resolve(__dirname, '../benchmarks/solr-history')
        const select = async (file) =>
          app.evaluate(({ dialog }, file) => {
            dialog.showOpenDialog = async () => ({
              canceled: false,
              filePaths: [file],
            })
          }, file)
        await select(jar)
        await click('打开 JAR')
        await ready('.tree strong[title$="solr-core-8.11.1.jar"]')
        await click('可达性')
        await page.locator('.search input').fill('LogWatcher:')
        await page
          .locator(
            '.method[title*="logging.LogWatcher: org.apache.solr.common.SolrDocumentList getHistory("]',
          )
          .click()
        await page.locator('.config label').filter({ hasText: '目标方法' }).locator('button').click()
        await page.locator('.search input').fill('Log4j2Watcher:')
        await page
          .locator(
            '.method[title$="Log4j2Watcher: long getTimestamp(org.apache.logging.log4j.core.LogEvent)>"]',
          )
          .click()
        await page.getByLabel('最大深度').fill('3')
        await page.getByLabel('依赖运行时绑定').check()
        await page.getByLabel('公告编号', { exact: true }).fill('')
        await click('搜索路径')
        await ready('.row')
        assert.match(await page.locator('.row').first().innerText(), /getTimestamp/)
        await capture('desktop-solr-chain')
        await click('CVE 复核')
        await page.getByLabel('CVE 复核编号').fill('CVE-2021-44228')
        await select(path.join(demo, 'reviewed-subset.json'))
        await click('离线公告')
        await select(path.join(demo, '8.11.1/dependencies.cdx.json'))
        await click('下游 SBOM')
        await click('离线对照')
        await ready('.cases article')
        assert.match(await page.locator('.cases').innerText(), /已匹配版本均在范围外/)
        await capture('desktop-solr-case')
        console.log('Solr comparison passed')
      }
      assert.deepEqual(problems, [])
      console.log('Desktop Full integration passed')
    } catch (e) {
      console.error(problems, (await page.locator('body').innerText()).slice(-650))
      await capture('desktop-failure')
      throw e
    }
  } finally {
    await app.close()
  }
}
smoke().catch((e) => {
  console.error(e)
  process.exitCode = 1
})
