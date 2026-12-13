<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import {
  Network,
  FolderOpen,
  Archive,
  Search,
  Play,
  ChevronDown,
  ChevronRight,
  Box,
  Braces,
  GitFork,
  Route,
  FileCode2,
  Bot,
  Download,
  PanelRight,
  PanelLeft,
  FileJson,
  X,
  CornerDownRight,
  Activity,
  Square,
  Check,
  CircleAlert,
  ArrowRight,
  Layers,
  Sun,
  Moon,
  Settings2,
  ShieldCheck,
  ListChecks,
  FlaskConical,
} from '@lucide/vue'
import AdvisoryPanel from './AdvisoryPanel.vue'
import BenchmarkPanel, { type BenchReport } from './BenchmarkPanel.vue'
import GraphCanvas from './GraphCanvas.vue'
import { short, owner, type Graph, type Evidence, type Klass, type Example, type Flow } from './types'

const api = window.studio
const graph = shallowRef<Graph>()
const canvas = ref<InstanceType<typeof GraphCanvas>>()
const classes = shallowRef<Klass[]>([])
const examples = shallowRef<Example[]>([])
const workspace = ref(''),
  java = ref(''),
  tab = ref('graph'),
  light = ref(false)
const source = ref(''),
  target = ref(''),
  pickTarget = ref(false),
  filter = ref(''),
  preset = ref(-1)
const method = ref(''),
  selected = ref(''),
  algorithm = ref('CHA'),
  mode = ref('CG')
const cve = ref('')
const runtimeDependent = ref(false)
const validCve = computed(() => !cve.value.trim() || /^CVE-\d{4}-\d{4,16}$/i.test(cve.value.trim()))
const gapLabels: Record<string, string> = {
  FILTER_SCOPE: '初始化过程被过滤，可扩大范围复核',
  DYNAMIC_PROXY: '动态代理',
  REFLECTION: '反射',
  JVM_CALLBACK: 'JVM 回调',
  TRACE_SCOPE: '调用记录的构建或端点不匹配',
  TRACE_OUTSIDE_GRAPH: '记录中的方法序列未出现在静态结果中',
  SEARCH_LIMIT: '搜索触及上限，范围不完整',
  DYNAMIC_DISPATCH: '运行时绑定待核对，需要部署配置或同一次调用记录',
  COMPONENT_IDENTITY: '组件身份待核实',
  COVERAGE_MAPPING: '覆盖报告无法可靠映射',
  COVERAGE_WITHOUT_PATH: '目标行有覆盖，但当前起点未找到路径',
  UNRESOLVED_CONDITION: '存在无法判定的路径条件',
  MISSING_CONDITION: '仅有方法路径，缺少公告适用条件',
}
const condition = ref(''),
  siteLine = ref<number | string>('')
const validLine = computed(
  () =>
    Number.isInteger(siteLine.value) && Number(siteLine.value) > 0 && Number(siteLine.value) <= 2147483647,
)
const siteLabels: Record<string, string> = {
  MATCH: '条件匹配',
  EXCLUDED_ON_PATHS: '已排除所查路径',
  INCONCLUSIVE: '证据不足',
  NO_PATH_IN_SCOPE: '范围内无路径',
  CONTRADICTED: '操作数不符',
  GUARDED: '保护分支排除',
  UNKNOWN: '未判定',
  NULL: '接收者为空',
  ZERO: '整数除数为零',
  NON_ZERO: '整数除数非零',
  NON_NULL: '接收者非空',
  NO_MATCHING_OPERATION_ON_LINE: '未找到对应操作，请核对行号和调试信息',
  BRANCH_EXCLUDES_LINE: '当前实参不会进入该行',
  AMBIGUOUS_LINE: '同一行有多个可能的操作',
  AMBIGUOUS_CALL: '调用点不唯一或缺失',
  UNRESOLVED_OPERAND: '无法确定操作数的值',
  NO_BODY: '缺少方法体',
  EXCEPTION_FLOW: '暂不支持异常处理分支',
  IMPLICIT_CALL: '无法还原隐式调用',
  TYPE_MISMATCH: '操作数类型不匹配',
}
const level = ref('METHOD'),
  detail = ref('STANDARD'),
  graphType = ref('cg')
const depth = ref(12),
  paths = ref(100),
  libraries = ref(false),
  constructors = ref(false),
  exceptions = ref(false)
const status = ref('准备分析环境'),
  error = ref(''),
  busy = ref(''),
  left = ref(true),
  right = ref(true),
  settings = ref(false)
const result = shallowRef<Evidence>(),
  revision = ref(0),
  index = ref(0),
  packet = ref(''),
  answer = ref(''),
  model = ref('')
const flow = shallowRef<Flow>(),
  report = shallowRef<{ json: unknown; markdown: string }>(),
  md = ref(true)
const graphSource = ref(''),
  graphAlgorithm = ref(''),
  graphLevel = ref('METHOD'),
  expanded = ref<string[]>([])
const packetGaps = computed<string[]>(() =>
  packet.value ? (JSON.parse(packet.value).investigation?.gaps ?? []) : [],
)
const bench = shallowRef<BenchReport>()
const tabs = [
  ['graph', '关系图', GitFork],
  ['reach', '可达性', Route],
  ['case', 'CVE 复核', ShieldCheck],
  ['flow', '数据流', FileCode2],
  ['report', '报告', FileJson],
  ['ai', 'AI 复核', Bot],
  ['benchmark', '评测', ListChecks],
] as const
const presets = ['菱形调用图', '参数来源与常量', '接口多态', '递归与出口', '循环与分支', '图书馆服务']
const kinds: Record<string, string> = { cg: '调用图', cfg: '语句 CFG', blocks: '基本块 CFG', icfg: 'ICFG' }
const levels = { PACKAGE: '包', CLASS: '类', METHOD: '方法', CALL_SITE: '调用点' }
const visible = computed(() => {
  const term = filter.value.trim().toLowerCase()
  if (!term) return classes.value
  return classes.value
    .map((c) => ({ ...c, methods: c.methods.filter((m) => m.signature.toLowerCase().includes(term)) }))
    .filter((c) => c.methods.length)
})
const node = computed(() => graph.value?.nodes.find((n) => n.id === selected.value))
const witness = computed(() => result.value?.paths[index.value - 1])
const attachments = ref({ sbom: '', jacoco: '', invocation: '' })
const canAttach = computed(() => preset.value < 0 && /\.jar$/i.test(workspace.value))
const component = computed(() => result.value?.reviewEvidence?.component)
const invocation = computed(() => result.value?.reviewEvidence?.invocation)
const coverage = computed(() => result.value?.reviewEvidence?.coverage)
const reviewLabels: Record<string, string> = {
  CHAIN_MATCH: '与静态路径一致',
  OTHER_ENDPOINTS: '起点或目标不同',
  BUILD_MISMATCH: '构建摘要不符',
  UNMODELED_CHAIN: '静态结果中无此链',
  HASH_MATCH: 'SHA-256 一致',
  COORDINATE_ONLY: '仅坐标一致',
  HASH_MISMATCH: '哈希不符',
  NO_MATCH: '未匹配',
  AMBIGUOUS: '多个候选',
  UNVERIFIED: '缺少可比信息',
  LINE_OBSERVED: '有指令覆盖',
  LINE_NOT_OBSERVED: '未观察到覆盖',
  METHOD_NOT_REPORTED: '报告未匹配目标方法',
  LINE_NOT_REPORTED: '报告缺少此行',
  AMBIGUOUS_REPORT: '模块或记录重复',
  INCONSISTENT_REPORT: '计数不一致',
  LINE_NOT_IN_METHOD: '行号不属于目标方法',
  SHARED_LINE: '多个方法共用此行',
  CLASS_NOT_IN_JAR: '目标类不在当前 JAR 中',
  AMBIGUOUS_CLASS: '多版本或重复类',
  NO_DEBUG_MAPPING: '缺少调试信息',
  CLASS_MISMATCH: '类名不一致',
}
function detach(kind: 'sbom' | 'jacoco' | 'invocation') {
  attachments.value[kind] = ''
  resetEvidence()
}
async function attach(kind: 'sbom' | 'jacoco' | 'invocation') {
  await run('选择证据', async () => {
    const file = await api.open(kind)
    if (file) {
      attachments.value[kind] = file
      resetEvidence()
    }
  })
}
const chain = computed(() => witness.value?.methodSignatures || [])
const links = computed(
  () => graph.value?.edges.filter((e) => e.source === selected.value || e.target === selected.value) || [],
)
const title = computed(() => workspace.value.split(/[\\/]/).pop())
const metadata = computed(() =>
  Object.entries(node.value?.details || {}).filter(
    ([k, v]) => k !== 'signature' && v !== '' && v !== undefined,
  ),
)
const config = () => ({
  source: source.value,
  target: target.value,
  algorithm: algorithm.value,
  mode: mode.value,
  depth: depth.value,
  paths: paths.value,
  level: level.value,
  libraries: libraries.value,
  constructors: constructors.value,
  exceptions: exceptions.value,
})
function resetEvidence() {
  result.value = undefined
  index.value = 0
  packet.value = ''
  answer.value = ''
  if (graphType.value === 'witness') {
    graph.value = undefined
    graphType.value = 'cg'
  }
}
watch([cve, runtimeDependent], resetEvidence, { flush: 'sync' })
watch(index, () => {
  packet.value = ''
  answer.value = ''
})
watch(
  [source, algorithm, depth, libraries, constructors, exceptions],
  () => {
    graph.value = undefined
    graphSource.value = ''
    report.value = undefined
  },
  { flush: 'sync' },
)
watch(
  [target, mode],
  () => {
    condition.value = ''
    siteLine.value = ''
  },
  { flush: 'sync' },
)
watch(
  [source, target, algorithm, depth, paths, libraries, constructors, mode, condition, siteLine],
  resetEvidence,
  {
    flush: 'sync',
  },
)
function setSource(s: string) {
  source.value = s
  method.value = s
  flow.value = undefined
  if (!expanded.value.includes(owner(s))) expanded.value.push(owner(s))
}
function toggle(cls: string) {
  expanded.value = expanded.value.includes(cls)
    ? expanded.value.filter((c) => c !== cls)
    : [...expanded.value, cls]
}
function choose(s: string) {
  method.value = s
  if (pickTarget.value) {
    target.value = s
    pickTarget.value = false
  } else setSource(s)
}
async function run(label: string, action: () => Promise<void>) {
  if (busy.value) return
  busy.value = label
  error.value = ''
  const start = performance.now()
  try {
    await action()
    status.value = label + '完成  ·  ' + ((performance.now() - start) / 1000).toFixed(1) + ' s'
  } catch (e) {
    error.value = String(e).replace(/^.*?Error: (?:Error: )?/, '')
    status.value = '未完成'
  } finally {
    busy.value = ''
  }
}
async function loadExample(i: number) {
  const e = examples.value[i]
  if (!e) return
  await run('加载示例', async () => {
    if (preset.value < 0) classes.value = await api.query<Klass[]>({ op: 'scan', example: true })
    resetWorkspace()
    workspace.value = presets[i]
    preset.value = i
    setSource(e.sourceMethodSignature)
    target.value = e.targetMethodSignature
    algorithm.value = e.recommendedAlgorithm
    mode.value = i === 1 ? 'UNKNOWN_SOURCE' : 'CG'
    depth.value = 12
    paths.value = 100
    level.value = 'METHOD'
    constructors.value = false
    libraries.value = false
    tab.value = i === 1 ? 'reach' : 'graph'
    if (i === 1) await search()
    else await build(i === 4 ? 'cfg' : 'cg')
  })
}
function resetWorkspace() {
  cve.value = ''
  runtimeDependent.value = false
  attachments.value = { sbom: '', jacoco: '', invocation: '' }
  graph.value = undefined
  flow.value = undefined
  report.value = undefined
  graphSource.value = ''
  graphType.value = 'cg'
  level.value = 'METHOD'
  mode.value = 'CG'
  resetEvidence()
  source.value = ''
  target.value = ''
  method.value = ''
  selected.value = ''
  expanded.value = []
  filter.value = ''
  pickTarget.value = false
  tab.value = 'graph'
}
async function open(kind: 'dir' | 'jar') {
  await run('打开工作区', async () => {
    const path = await api.open(kind)
    if (!path) return
    const scanned = await api.query<Klass[]>({ op: 'scan' })
    resetWorkspace()
    workspace.value = path
    classes.value = scanned
    preset.value = -1
    const all = scanned.flatMap((c) => c.methods)
    const m = all.find((m) => m.mainMethod) || all.find((m) => m.concrete && !m.methodName.startsWith('<'))
    if (m) setSource(m.signature)
  })
}
async function build(op: string) {
  const view = await api.query<Graph>({ ...config(), op })
  graph.value = view
  graphType.value = op
  graphLevel.value = level.value
  graphSource.value = source.value
  graphAlgorithm.value = algorithm.value
  selected.value = view.nodes.find((n) => n.id === source.value)?.id || view.nodes[0]?.id || ''
  tab.value = 'graph'
  report.value = undefined
}
async function project() {
  if (graphType.value !== 'cg' || !graph.value) return
  await run('切换粒度', async () => {
    graph.value = await api.query<Graph>({ op: 'project', level: level.value })
    selected.value = graph.value.nodes[0]?.id || ''
    graphLevel.value = level.value
    report.value = undefined
  })
}
async function includeInitialization() {
  constructors.value = true
  await run('包含初始化后重查', search)
}
async function search() {
  resetEvidence()
  const site =
    mode.value === 'CG' && condition.value ? { condition: condition.value, line: siteLine.value } : {}
  const files =
    mode.value === 'CG' && canAttach.value
      ? {
          invocation: !!attachments.value.invocation,
          sbom: !!attachments.value.sbom,
          jacoco: !!condition.value && !!attachments.value.jacoco,
        }
      : {}
  const r = await api.query<{ revision: number; report: string }>({
    ...config(),
    ...site,
    ...files,
    cve: cve.value.trim(),
    runtimeDependent: runtimeDependent.value,
    op: 'reach',
  })
  result.value = JSON.parse(r.report)
  revision.value = r.revision
  index.value = result.value?.triage.preferredPath ?? 0
}
async function inspect() {
  tab.value = 'ai'
  packet.value = ''
  answer.value = ''
  await run('准备证据', async () => {
    packet.value = await api.query<string>({ op: 'preview', revision: revision.value, index: index.value })
  })
}
async function review() {
  answer.value = ''
  await run('AI 复核', async () => {
    answer.value = await api.query<string>({
      op: 'review',
      revision: revision.value,
      index: index.value,
      model: model.value,
    })
  })
}
async function save(type: string, data: string) {
  try {
    if (await api.save(type, data)) status.value = '文件已保存'
  } catch (e) {
    error.value = String(e)
  }
}
function select(id: string) {
  selected.value = id
  canvas.value?.center(id)
}
function showPath() {
  const sigs = chain.value
  if (!sigs.length) return
  if (
    !graph.value ||
    graph.value.nodes.length > 300 ||
    graph.value.edges.length > 650 ||
    !sigs.every(
      (s, i) =>
        graph.value!.nodes.some((n) => n.id === s) &&
        (!i || graph.value!.edges.some((e) => e.source === sigs[i - 1] && e.target === s)),
    )
  ) {
    graph.value = {
      nodes: [...new Set(sigs)].map((s) => ({
        id: s,
        label: short(s),
        kind: 'method',
        group: owner(s),
        details: {},
        fanIn: 0,
        fanOut: 0,
        recursive: false,
      })),
      edges: sigs.slice(1).map((s, i) => ({ source: sigs[i], target: s, kind: 'path' })),
    }
    graphType.value = 'witness'
    graphSource.value = sigs[0]
    graphAlgorithm.value = algorithm.value
    report.value = undefined
  }
  selected.value = sigs[0]
  tab.value = 'graph'
}
async function exportReport() {
  report.value = undefined
  await run('生成报告', async () => {
    report.value = await api.query({ op: 'report', level: graphLevel.value, detail: detail.value })
  })
}
function action() {
  if (tab.value === 'benchmark')
    return run('离线评测', async () => {
      bench.value = undefined
      bench.value = await api.query<BenchReport>({ op: 'benchmark' })
    })
  if (tab.value === 'reach') return run('搜索路径', search)
  if (tab.value === 'flow')
    return run('分析数据流', async () => {
      flow.value = await api.query<Flow>({ ...config(), op: 'flow' })
    })
  if (tab.value === 'report') return exportReport()
  return run('构建关系图', () => build(graphType.value === 'witness' ? 'cg' : graphType.value))
}
const actionLabel = computed(
  () =>
    ({ benchmark: '运行评测', reach: '搜索路径', flow: '分析数据流', report: '生成报告' })[tab.value] ||
    '构建关系图',
)
const canRun = computed(() =>
  tab.value === 'benchmark'
    ? true
    : tab.value === 'report'
      ? graphType.value === 'cg' && !!graph.value
      : tab.value === 'reach'
        ? validCve.value &&
          !!target.value &&
          (!!source.value || mode.value === 'UNKNOWN_SOURCE') &&
          (!condition.value || validLine.value)
        : !!source.value,
)
async function stop() {
  await api.stop()
  resetWorkspace()
  classes.value = []
  workspace.value = ''
  preset.value = -1
  status.value = '已停止，请重新选择项目或示例'
}
onMounted(async () => {
  await run('启动引擎', async () => {
    const init = await api.query<{ examples: Example[]; java: string; runtime: string }>({ op: 'init' })
    examples.value = init.examples
    java.value = init.java + ' · ' + init.runtime
  })
  if (examples.value.length) await loadExample(0)
})
</script>
<template>
  <div class="studio" :class="{ light }">
    <header>
      <div class="logo"><Network /></div>
      <strong>TestCaseDroid</strong> <span class="edition">Studio</span><i />
      <button @click="open('dir')" :disabled="!!busy"><FolderOpen />打开目录</button>
      <button @click="open('jar')" :disabled="!!busy"><Archive />打开 JAR</button>
      <div class="example">
        <FlaskConical /><select
          aria-label="内置示例"
          :value="preset"
          :disabled="!!busy"
          @change="loadExample(Number(($event.target as HTMLSelectElement).value))"
        >
          <option :value="-1" disabled>内置示例</option>
          <option v-for="(e, i) in examples" :value="i" :key="i">{{ presets[i] || e.title }}</option>
        </select>
      </div>
      <div class="grow" />
      <button title="切换主题" @click="light = !light"><Sun v-if="!light" /><Moon v-else /></button>
      <button title="切换项目面板" @click="left = !left"><PanelLeft /></button>
      <button title="切换检查器" @click="right = !right"><PanelRight /></button>
    </header>
    <div class="workspace">
      <aside v-if="left" class="project">
        <div class="heading">
          <FolderOpen />项目结构<span class="grow" /><small>{{ classes.length }} 个类</small>
        </div>
        <label class="search"><Search /><input v-model="filter" placeholder="搜索类或方法" /></label>
        <div class="tree">
          <strong :title="workspace"><Box />{{ title || '未打开项目' }}</strong>
          <div v-for="cls in visible" :key="cls.className">
            <button @click="toggle(cls.className)" :title="cls.className">
              <ChevronDown v-if="filter || expanded.includes(cls.className)" /><ChevronRight v-else />
              <b class="cls">C</b><span>{{ cls.shortName }}</span>
            </button>
            <template v-if="filter || expanded.includes(cls.className)">
              <button
                v-for="m in cls.methods"
                :key="m.signature"
                :title="m.signature"
                class="method"
                :class="{ active: m.signature === method }"
                :disabled="!!busy"
                @click="choose(m.signature)"
              >
                <b>m</b><span>{{ short(m.signature) }}</span>
              </button>
            </template>
          </div>
          <p v-if="!visible.length">未找到匹配的类</p>
        </div>
        <fieldset :disabled="!!busy" class="config">
          <div class="heading">
            <Settings2 />分析配置
            <div class="grow" />
            <button @click="settings = !settings">{{ settings ? '收起' : '更多' }}</button>
          </div>
          <label
            >起点方法<button :title="source" :class="{ focused: !pickTarget }" @click="pickTarget = false">
              {{ short(source) || '从项目树选择' }}
            </button></label
          >
          <label
            >目标方法<button :title="target" :class="{ focused: pickTarget }" @click="pickTarget = true">
              {{ short(target) || '从项目树选择' }}
            </button></label
          >
          <div v-if="settings" class="checks">
            <label><input type="checkbox" v-model="libraries" />CG 包含库方法</label>
            <label><input type="checkbox" v-model="constructors" />包含构造方法和静态初始化</label>
            <label><input type="checkbox" v-model="exceptions" />CFG 异常边</label>
          </div>
          <div class="pair">
            <label
              >算法<select v-model="algorithm">
                <option v-for="a in ['CHA', 'Spark', 'RTA', 'VTA']" :key="a">{{ a }}</option>
              </select></label
            >
            <label>最大深度<input type="number" min="0" max="10000" v-model.number="depth" /></label>
          </div>
        </fieldset>
      </aside>
      <main>
        <nav>
          <button
            v-for="[id, name, icon] in tabs"
            :key="id"
            :class="{ active: tab === id }"
            @click="tab = id"
            :disabled="!!busy"
          >
            <component :is="icon" />{{ name }}
          </button>
          <div class="grow" />
          <button class="stop" v-if="busy" @click="stop" title="终止引擎并关闭工作区"><Square />停止</button>
          <button class="run" v-else-if="tab !== 'ai' && tab !== 'case'" :disabled="!canRun" @click="action">
            <Play />{{ actionLabel }}
          </button>
        </nav>
        <AdvisoryPanel
          :key="workspace"
          v-show="tab === 'case'"
          v-model:cve="cve"
          v-model:model="model"
          :busy="!!busy"
          :workspace="preset >= 0 ? '' : workspace"
          :result="result"
          :revision="revision"
          :run="run"
          @reach="tab = 'reach'"
          @save="save('json', $event)"
        />
        <div class="error" v-if="error">
          <CircleAlert />{{ error }}<button @click="error = ''"><X /></button>
        </div>
        <div v-if="pickTarget" class="notice">
          请在项目树中选择目标方法<button @click="pickTarget = false">取消</button>
        </div>
        <div v-if="tab === 'graph'" class="page">
          <fieldset class="tools" :disabled="!!busy">
            <button
              v-for="(name, id) in kinds"
              :key="id"
              :class="{ active: graphType === id }"
              :disabled="!source"
              @click="run('构建关系图', () => build(id))"
            >
              {{ name }}
            </button>
            <span class="grow" />
            <template v-if="graphType === 'cg'"
              ><Layers /><select aria-label="调用图粒度" v-model="level" @change="project">
                <option v-for="(name, id) in levels" :key="id" :value="id">{{ name }}</option>
              </select></template
            >
            <small v-if="graphType === 'witness'">仅当前路径</small>
          </fieldset>
          <div class="split" v-if="graph">
            <div class="page">
              <div class="crumb" :title="graphSource">
                {{ owner(graphSource).split('.').pop() }} <ChevronRight />
                <span>{{ short(graphSource) }}</span>
                <div class="grow" />
                {{ graphAlgorithm }}
              </div>
              <GraphCanvas
                ref="canvas"
                :graph="graph"
                :selected="selected"
                :source="graphSource"
                :target="target"
                :chain="chain"
                @select="selected = $event"
                @export="save('svg', $event)"
              />
            </div>
            <aside class="inspector" v-if="right && node">
              <div class="heading"><Braces />节点检查器</div>
              <div class="inspect">
                <strong>{{ node.kind === 'method' ? short(node.id) : node.label }}</strong>
                <p>{{ node.id }}</p>
                <div class="split" v-if="node.kind === 'method'">
                  <button :disabled="!!busy" @click="setSource(node.id)">设为起点</button>
                  <button :disabled="!!busy" @click="target = node.id">设为目标</button>
                </div>
                <h4>关联节点 · {{ links.length }}</h4>
                <button
                  v-for="(edge, i) in links"
                  :key="i"
                  class="link"
                  :title="edge.callSite || edge.kind"
                  @click="select(edge.source === selected ? edge.target : edge.source)"
                >
                  <CornerDownRight :class="{ reverse: edge.source !== selected }" />
                  <span>{{ short(edge.source === selected ? edge.target : edge.source) }}</span>
                </button>
                <h4>属性</h4>
                <dl v-for="[key, val] in metadata" :key="key">
                  <dt>{{ key }}</dt>
                  <dd>{{ String(val) || '—' }}</dd>
                </dl>
              </div>
            </aside>
          </div>
          <div v-else class="empty"><Network />{{ busy || '选择起点，点击「构建关系图」' }}</div>
        </div>
        <div v-else-if="tab === 'reach'" class="page">
          <fieldset class="tools" :disabled="!!busy">
            搜索方式
            <select v-model="mode" aria-label="搜索方式">
              <option value="CG">CG 调用链</option>
              <option value="CFG">CFG 方法内</option>
              <option value="ICFG">ICFG 过程间</option>
              <option value="BICFG">逆向调用链</option>
              <option value="UNKNOWN_SOURCE">未知入口回溯</option>
            </select>
            路径上限<input type="number" min="1" max="500" v-model.number="paths" />
            <div class="grow" />
            <button v-if="result" @click="save('json', JSON.stringify(result, null, 2))">
              <Download />导出 JSON
            </button>
          </fieldset>
          <fieldset class="tools triage-config" :disabled="!!busy">
            <label title="仅作复核编号，请根据已核实公告指定目标和条件"
              >公告
              <input aria-label="公告编号" v-model="cve" maxlength="25" placeholder="CVE-YYYY-NNNN（可选）"
            /></label>
            <label><input type="checkbox" v-model="runtimeDependent" />依赖运行时绑定</label>
            <small v-if="!validCve" class="dead">格式：CVE-年份-至少四位数字</small>
            <small v-else>{{
              cve.trim() ? '仅作复核编号，未核验受影响版本' : '如反射、注入或按配置选择实现'
            }}</small>
          </fieldset>
          <fieldset v-if="mode === 'CG'" class="tools" :disabled="!!busy">
            已知条件
            <select v-model="condition" aria-label="已知条件">
              <option value="">仅检查方法可达性</option>
              <option value="NULL">空引用 · NULL</option>
              <option value="ZERO">整数除零 · ZERO</option>
            </select>
            <template v-if="condition">
              目标行号
              <input v-model.number="siteLine" aria-label="目标行号" type="number" min="1" step="1" />
              <small v-if="!validLine">请输入目标方法内的源码行号</small>
              <b v-else-if="result?.siteStatus" class="site-status" :title="result.siteStatus">{{
                siteLabels[result.siteStatus]
              }}</b>
            </template>
          </fieldset>
          <fieldset v-if="mode === 'CG' && canAttach" class="tools review-files" :disabled="!!busy">
            外部证据
            <button :title="attachments.sbom" @click="attach('sbom')">
              <Box />{{ attachments.sbom || '选择 SBOM' }}
            </button>
            <button v-if="attachments.sbom" aria-label="移除 SBOM" @click="detach('sbom')">
              <X />
            </button>
            <button
              :disabled="!condition"
              :title="condition ? attachments.jacoco : '请先选择已知条件'"
              @click="attach('jacoco')"
            >
              <Activity />{{ attachments.jacoco || '选择 JaCoCo XML' }}
            </button>
            <button v-if="attachments.jacoco" aria-label="移除 JaCoCo" @click="detach('jacoco')">
              <X />
            </button>
            <button
              :title="attachments.invocation || '导入一条已有的脱敏调用链 JSON'"
              @click="attach('invocation')"
            >
              <Route />{{ attachments.invocation || '选择调用记录' }}
            </button>
            <button v-if="attachments.invocation" aria-label="移除调用记录" @click="detach('invocation')">
              <X />
            </button>
          </fieldset>
          <template v-if="result">
            <section v-if="result.reviewEvidence" class="review-strip">
              <div v-if="component" :title="component.sbomSha256">
                <Box /> 组件核验
                <b :class="{ dead: component.status === 'HASH_MISMATCH' }">{{
                  reviewLabels[component.status] || component.status
                }}</b>
                <code>{{ component.purl || component.name }}</code>
                <small>{{ component.componentCount }} 个清单项</small>
              </div>
              <div v-if="coverage" :title="coverage.xmlSha256">
                <Activity /> 测试覆盖
                <span v-if="coverage.methodCovered !== undefined">{{
                  coverage.methodCovered ? '方法有覆盖' : '方法未覆盖'
                }}</span>
                <b>L{{ coverage.line }} · {{ reviewLabels[coverage.status] || coverage.status }}</b>
                <small v-if="coverage.coveredInstructions !== undefined"
                  >执行 {{ coverage.coveredInstructions }} / 未执行
                  {{ coverage.missedInstructions }} 条指令</small
                >
              </div>
              <div v-if="invocation" :title="invocation.reportSha256">
                <Route />调用记录
                <b :class="{ dead: invocation.status !== 'CHAIN_MATCH' }">{{
                  reviewLabels[invocation.status]
                }}</b>
                <span v-if="invocation.matchingPaths?.length"
                  >路径 #{{ invocation.matchingPaths.join('、#') }}</span
                >
                <small>{{ invocation.frameCount }} 帧 · 自报记录，不验证参数或触发条件</small>
              </div>
              <small :title="result.reviewEvidence.jarSha256"
                >JAR SHA-256 · {{ result.reviewEvidence.jarSha256.slice(0, 16) }}…
                <template v-if="coverage"> · XML 未绑定构建；行覆盖不能证明调用路径或条件成立。</template>
              </small>
            </section>
            <div class="summary">
              <Activity />
              {{
                result.paths.length
                  ? '发现 ' + result.paths.length + ' 条路径'
                  : result.limits.length
                    ? '搜索未完成'
                    : '范围内未找到路径'
              }}
              <span v-if="result.limits.length">达到上限 {{ result.limits.join(', ') }}</span
              ><small>静态可达不代表漏洞成立</small>
              <div class="grow" />
              <button :disabled="!!busy" @click="inspect"><Bot />复核证据</button>
            </div>
            <section class="triage" :class="{ pending: result.triage.route === 'AGENT_REVIEW' }">
              <template v-if="result.triage.route === 'AGENT_REVIEW'">
                <Bot /><b>建议 Agent 复核</b>
                <span>{{ result.triage.gaps.map((g) => gapLabels[g] || g).join(' · ') }}</span>
                <span v-for="hint in result.triage.boundaries?.filter((b) => b !== 'FILTERED_INITIALIZER')" :key="hint">
                  {{ gapLabels[hint] || hint }}
                </span>
                <button v-if="result.triage.gaps.includes('FILTER_SCOPE') && !constructors"
                  :disabled="!!busy" @click="includeInitialization">包含初始化后重查</button>
                <button
                  v-if="index !== result.triage.preferredPath"
                  :disabled="!!busy"
                  @click="index = result.triage.preferredPath"
                >
                  定位 #{{ result.triage.preferredPath }}
                </button>
              </template>
              <template v-else
                ><Check /><b>静态结果</b
                ><span>已回答当前范围内的查询，无需调用模型。未验证实际触发。</span></template
              >
            </section>
            <div class="rows">
              <button
                v-for="p in result.paths"
                :key="p.index"
                :disabled="!!busy"
                class="row"
                :class="{ active: p.index === index }"
                @click="index = p.index"
              >
                <b>#{{ p.index }}</b
                ><span>{{ p.summary }}</span
                ><small>{{ p.argumentOrigins.join(', ') || '—' }}</small>
              </button>
            </div>
            <div v-if="witness" class="trace">
              <div class="heading">
                路径 #{{ index }} · 调用链与语句证据
                <div class="grow" />
                <button @click="showPath"><GitFork />图中定位</button>
              </div>
              <div v-if="witness.siteCheck" class="hop site-check" :title="witness.siteCheck.reason">
                <b>L{{ witness.siteCheck.line }}</b>
                {{ siteLabels[witness.siteCheck.status] }} ·
                {{ siteLabels[witness.siteCheck.reason] || witness.siteCheck.reason }}
              </div>
              <div v-for="(sig, i) in chain" :key="i" class="hop">
                <b>{{ i + 1 }}</b>{{ sig }}
              </div>
              <pre>{{ witness.statementTrace.join('\n') }}</pre>
            </div>
          </template>
          <div v-else class="empty"><Route />选择目标方法后搜索路径，或打开「参数来源与常量」示例。</div>
        </div>
        <div v-else-if="tab === 'flow'" class="page">
          <div v-if="flow" class="trace">
            <p>{{ flow.methodSignature }}</p>
            <div class="summary">
              圈复杂度 {{ flow.cyclomaticComplexity }} · 死存储 {{ flow.deadStoreCount }} ·
              {{ flow.units.length }} 条语句
            </div>
            <table>
              <thead>
                <tr>
                  <th>行号</th>
                  <th>Jimple</th>
                  <th>Live In</th>
                  <th>Live Out</th>
                  <th>Def-Use</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="u in flow.units" :key="u.index" :class="{ dead: u.deadStore }">
                  <td>{{ u.sourceLine > 0 ? u.sourceLine : '—' }}</td>
                  <td>{{ u.statement }} {{ u.deadStore ? ' · 死存储' : '' }}</td>
                  <td>{{ u.liveIn.join(', ') }}</td>
                  <td>{{ u.liveOut.join(', ') }}</td>
                  <td>{{ u.defUseLinks.join(', ') }}</td>
                </tr>
              </tbody>
            </table>
            <details>
              <summary>完整 Jimple</summary>
              <pre>{{ flow.rawJimple }}</pre>
            </details>
          </div>
          <div v-else class="empty"><FileCode2 />选择起点方法后，点击「分析数据流」。</div>
        </div>
        <div v-else-if="tab === 'report'" class="page">
          <fieldset class="tools" :disabled="!!busy">
            <select v-model="detail" @change="report = undefined" aria-label="报告详情">
              <option value="SUMMARY">摘要</option>
              <option value="STANDARD">标准</option>
              <option value="DETAILED">详细</option>
            </select>
            <button @click="md = true" :class="{ active: md }">Markdown</button>
            <button @click="md = false" :class="{ active: !md }">JSON</button>
            <div class="grow" />
            <button
              v-if="report"
              @click="save(md ? 'md' : 'json', md ? report.markdown : JSON.stringify(report.json, null, 2))"
            >
              <Download />导出报告
            </button>
          </fieldset>
          <div v-if="report" class="trace">
            <pre>{{ md ? report.markdown : JSON.stringify(report.json, null, 2) }}</pre>
          </div>
          <div class="empty" v-else>
            <FileJson />{{ canRun ? '按当前调用图快照和粒度生成报告。' : '请先构建调用图。' }}
          </div>
        </div>
        <BenchmarkPanel
          v-else-if="tab === 'benchmark'"
          :report="bench"
          :busy="!!busy"
          @export="save('json', JSON.stringify(bench, null, 2))"
        />
        <div v-else-if="tab === 'ai'" class="page">
          <fieldset class="tools" :disabled="!!busy">
            <Bot />mini-swe-agent
            <input v-model="model" class="grow" placeholder="支持工具调用的模型，例如 provider/model" />
            <button class="run" :disabled="!packet || !model.trim()" @click="review">
              发送证据并复核<ArrowRight />
            </button>
          </fieldset>
          <template v-if="packet">
            <div class="summary">
              <CircleAlert />仅发送预览中的证据。语句可能含敏感常量，模型服务可能收费。
            </div>
            <div class="split">
              <div class="trace">
                <h3>证据预览 {{ index ? '#' + index : '' }}</h3>
                <pre>{{ packet }}</pre>
              </div>
              <div class="trace">
                <h3>复核建议 · 仅显示通过字段核验的结果</h3>
                <p v-if="packetGaps.length" class="triage-hint">
                  当前证据：{{ packetGaps.map((g) => gapLabels[g] || g).join(' · ') }}
                </p>
                <p v-else class="triage-hint">当前选中范围无待核对项，可直接使用静态结果。</p>
                <pre>{{
                  answer ||
                  '需要配置 TCD_PYTHON、mini-swe-agent 2.4.6 和模型凭据。\n\n复核只允许查询当前证据，不提供终端或项目文件访问。'
                }}</pre>
              </div>
            </div>
          </template>
          <div v-else class="empty">
            <Bot />先在可达性页选中路径，再预览待发送的证据。
            <button :disabled="!!busy" @click="result ? inspect() : (tab = 'reach')">
              {{ result ? '预览证据' : '查看可达性' }}
            </button>
          </div>
        </div>
      </main>
    </div>
    <footer>
      <Activity v-if="busy" class="pulse" /><Check v-else />{{ busy ? busy + '…' : status }}
      <div class="grow" />
      Soot 4.7.1<i />Java {{ java }}<i />OPPO Sans 4.0
    </footer>
  </div>
</template>
