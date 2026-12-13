<script setup lang="ts">
import { ref, computed, shallowRef, watch } from 'vue'
import { FileJson, Box, Download, X, Bot, Search, GitFork, ArrowRight } from '@lucide/vue'
import type { Evidence } from './types'
type RecordRow = {
  ghsa: string
  title: string
  packageName: string
  range: string
  fixed: string
  severity: string
  updatedAt: string
  functions: string[]
  identity: string
  candidates: { source: string; version: string; comparison: string }[]
}
type Report = {
  cve: string
  source: string
  downstream: string
  jarSha256?: string
  inventoryCount: number
  embeddedCount: number
  status: string
  records: RecordRow[]
  gaps: string[]
  linkage: string
  evidenceLevel: string
  tools: {
    static_evidence: {
      methodStatus?: string
      paths?: number
      condition?: string
    }
  }
}
const props = defineProps<{
  workspace: string
  busy: boolean
  result?: Evidence
  revision: number
  run: (label: string, fn: () => Promise<void>) => Promise<void>
}>()
const cve = defineModel<string>('cve', { required: true })
const model = defineModel<string>('model', { required: true })
const emit = defineEmits<{ reach: []; save: [data: string] }>()
const snapshot = ref(''),
  bom = ref(''),
  answer = ref(''),
  caseRevision = ref(0)
const report = shallowRef<Report>()
const valid = computed(() => /^CVE-\d{4}-\d{4,16}$/i.test(cve.value.trim()))
const useQuery = computed(
  () =>
    !!props.result?.downstreamSha256 &&
    props.result.mode === 'CG' &&
    props.result.triage.advisory === cve.value.trim().toUpperCase(),
)
const rows = computed(() =>
  [...(report.value?.records || [])].sort((a, b) => b.candidates.length - a.candidates.length),
)
const labels: Record<string, string> = {
  NO_LINK: '还不能关联到下游方法',
  STATIC_PATH: '已找到静态调用路径',
  REPORTED_CHAIN: '用户提供的调用记录与静态路径一致',
  NO_PATH_IN_SCOPE: '当前分析范围内没有找到路径',
  INCONCLUSIVE: '搜索未完成，无法排除路径',
  ADVISORY: '缺少有效公告',
  INVENTORY: '需核实依赖清单',
  VERSION: '版本范围待确认',
  FUNCTION: '缺少精确方法映射',
  DOWNSTREAM: '需核对下游调用证据',
  SCOPE: '分析范围待核对',
  RUNTIME: '运行时证据不足',
  CONDITION: '需核对适用条件',
  NO_QUERY: '未关联下游查询',
  NOT_ESTABLISHED: '未建立方法关联',
  SIGNATURE_MATCH: '完整签名一致',
  UNCONFIRMED_MAPPING: '未确认目标映射',
  OUT_OF_RANGE: '范围外',
  IN_RANGE: '范围内',
  UNKNOWN: '无法比较',
  NO_IN_RANGE_CANDIDATE: '已匹配版本均在范围外',
  REVIEW_REQUIRED: '待复核',
  SCOPED_EVIDENCE: '已关联静态证据',
}
function clear() {
  report.value = undefined
  answer.value = ''
}
watch([cve, snapshot, bom, () => props.revision, () => props.result], clear)
watch(
  () => props.workspace,
  () => {
    snapshot.value = ''
    bom.value = ''
    clear()
  },
)
async function choose(kind: 'advisoryFile' | 'caseSbom') {
  await props.run('选择复核文件', async () => {
    const file = await window.studio.open(kind)
    if (file) {
      clear()
      if (kind === 'advisoryFile') snapshot.value = file
      else bom.value = file
    }
  })
}
async function check() {
  await props.run('公告与下游对照', async () => {
    clear()
    const r = await window.studio.query<{ revision: number; report: string }>({
      op: 'advisory',
      cve: cve.value.trim(),
      caseSbom: !!bom.value,
      advisoryFile: !!snapshot.value,
      useQuery: useQuery.value,
      revision: props.revision,
    })
    report.value = JSON.parse(r.report)
    caseRevision.value = r.revision
  })
}
async function review() {
  await props.run('Agent 复核', async () => {
    answer.value = ''
    answer.value = await window.studio.query<string>({
      op: 'reviewCase',
      revision: caseRevision.value,
      model: model.value,
    })
  })
}
</script>
<template>
  <section class="page cases">
    <fieldset class="tools" :disabled="busy">
      <label
        >上游公告 <input aria-label="CVE 复核编号" v-model="cve" placeholder="CVE-YYYY-NNNN" maxlength="25"
      /></label>
      <button @click="choose('advisoryFile')" :title="snapshot">
        <FileJson />{{ snapshot || '离线公告' }}
      </button>
      <button v-if="snapshot" aria-label="移除公告" @click="snapshot = ''">
        <X />
      </button>
      <button @click="choose('caseSbom')" :title="bom"><Box />{{ bom || '下游 SBOM' }}</button>
      <button v-if="bom" aria-label="移除下游清单" @click="bom = ''">
        <X />
      </button>
      <div class="grow" />
      <button class="run" :disabled="!workspace || !valid" @click="check">
        <Search />{{ snapshot ? '离线对照' : '查询 GitHub' }}
      </button>
    </fieldset>
    <div class="trace">
      <div class="block">
        <div class="line">
          <GitFork /><b>下游项目</b
          ><code>{{ workspace.split(/[\\/]/).pop() || '请先打开下游应用 JAR 或编译目录' }}</code>
          <div class="grow" />
          <button :disabled="busy" @click="emit('reach')">静态可达性<ArrowRight /></button>
        </div>
        <p>
          {{
            snapshot ? '本地快照 · 不联网，来源未核实' : '在线查询仅向 GitHub 提交 CVE 编号和固定筛选条件。'
          }}
          {{ useQuery ? '将对照当前下游查询的构建与目标。' : '尚未关联静态查询。目录项目请附下游清单。' }}
        </p>
      </div>
      <template v-if="report">
        <div class="line">
          <h3>{{ report.cve }}</h3>
          <b class="flag">{{ labels[report.status] }}</b>
          <div class="grow" />
          <button @click="emit('save', JSON.stringify(report, null, 2))"><Download />导出复核 JSON</button>
        </div>
        <p>
          JAR 坐标 {{ report.embeddedCount }} 项 · 清单坐标 {{ report.inventoryCount }} 项 ·
          不代表运行时已加载
        </p>
        <div class="summary-box">
          <div class="line">
            <b>{{ labels[report.evidenceLevel] }}</b><span>{{ labels[report.linkage] }}</span>
            <span v-if="report.tools.static_evidence.methodStatus"
              >{{ report.tools.static_evidence.methodStatus }} ·
              {{ report.tools.static_evidence.paths }} 条路径 ·
              {{ report.tools.static_evidence.condition }}</span
            >
            <span>未验证触发条件</span>
          </div>
          <p v-if="report.gaps.length">
            {{ report.gaps.map((g) => labels[g] || g).join(' · ') }}
          </p>
        </div>
        <div v-if="report.gaps.length" class="block">
          <details>
            <summary>mini-swe-agent · 预览四个只读 Java 工具将返回的证据</summary>
            <pre>{{ JSON.stringify(report.tools, null, 2) }}</pre>
          </details>
          <p>模型仅复核上述证据并建议先补哪一项，不能改变静态分析结果。</p>
          <div class="line">
            <input
              v-model="model"
              class="grow"
              :disabled="busy"
              placeholder="provider/model · 发送可能产生费用"
            />
            <button :disabled="busy || !model.trim()" @click="review"><Bot />发送摘要并复核</button>
          </div>
          <pre v-if="answer">{{ answer }}</pre>
        </div>
        <h3>上游公告条目 · {{ rows.length }}</h3>
        <article v-for="(row, i) in rows" :key="i">
          <div class="line">
            <code>{{ row.packageName }}</code><span class="muted">{{ row.ghsa }} · {{ row.severity }}</span>
          </div>
          <p>{{ row.title }}</p>
          <div class="line">
            <span>范围 {{ row.range || '未知' }}</span
            ><span>首次修复 {{ row.fixed || '未列出' }}</span>
            <span v-if="!row.candidates.length" class="muted">未在清单中匹配</span>
            <b v-for="item in row.candidates" :key="item.source + item.version"
              >{{ item.source }} · {{ item.version }} · {{ labels[item.comparison] }}</b
            >
          </div>
          <p v-if="row.identity === 'POSSIBLE_UPSTREAM_ARTIFACT'">
            当前 JAR 可能是上游组件本身，不能代替下游项目。
          </p>
          <p v-if="!row.functions.length">公告未列函数，需维护方确认完整签名。</p>
          <pre v-else>{{ row.functions.join('\n') }}</pre>
        </article>
      </template>
      <div v-else class="empty">
        <Search /><b>复核下游项目与上游公告的关系</b
        ><span>选择下游构建，填写 CVE；需要时再对照同一构建的静态证据。</span>
      </div>
    </div>
  </section>
</template>
<style scoped>
.cases .tools {
  flex-wrap: wrap;
  height: auto;
  padding: 8px 14px;
}
.tools button {
  max-width: 200px;
  overflow: hidden;
}
.tools label,
.line {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.tools input {
  width: 175px;
}
.block,
article,
.summary-box {
  padding: 14px 4px;
  border-bottom: 1px solid var(--line);
}
.line input {
  min-width: 200px;
}
.line b,
code {
  color: var(--blue);
  overflow-wrap: anywhere;
}
.summary-box {
  background: var(--tint);
  padding: 12px;
}
article p,
.muted,
p {
  color: var(--dim);
  line-height: 1.6;
  margin: 7px 0;
  overflow-wrap: anywhere;
}
details {
  margin: 0 0 12px;
}
summary {
  cursor: pointer;
  color: var(--blue);
}
.empty {
  height: 50%;
  text-align: center;
}
</style>
