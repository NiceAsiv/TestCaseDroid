<script lang="ts">
interface Suite {
  total: number
  failed: number
  cases: { name: string; expected: string; actual: string; pass: boolean }[]
}
export interface BenchReport {
  engine: Suite
  evidence: Suite & {
    matched: number
    excluded: number
    inconclusive: number
    controls: number
    wrong: number
  }
  agent: Suite
  java: string
  elapsedMs: number
  createdAt: string
  passed: boolean
}
</script>
<script setup lang="ts">
import { computed, ref } from 'vue'
import { ListChecks, Download, Search, Check, X } from '@lucide/vue'
const props = defineProps<{ report?: BenchReport; busy: boolean }>()
defineEmits<{ export: [] }>()
const suites = {
  engine: [
    'EngineBench',
    '现场分析',
    '现场构建内置 CHA 调用图。核对路径数量、重载、递归与搜索上限。d 为深度，p 为路径上限。',
  ],
  evidence: [
    'EvidenceBench',
    '归档核对',
    '比对 Juliet 归档的标签与路径证据，另含 1 项记录数检查。未重新编译或分析 Juliet。',
  ],
  agent: [
    'AgentBench',
    '协议测试',
    '使用固定样例验证错误引用与越界结论是否被拒绝。不调用模型，不代表模型准确率。',
  ],
} as const
const active = ref<keyof typeof suites>('engine')
const query = ref('')
const failedOnly = ref(false)
const evidence = computed(() => props.report?.evidence)
const rows = computed(() => {
  const term = query.value.trim().toLowerCase()
  return (
    props.report?.[active.value].cases.filter(
      (c) =>
        (!failedOnly.value || !c.pass) &&
        [c.name, c.expected, c.actual].some((s) => s.toLowerCase().includes(term)),
    ) ?? []
  )
})
function select(key: keyof typeof suites) {
  active.value = key
  query.value = ''
  failedOnly.value = false
}
</script>
<template>
  <section class="page benchmark">
    <div class="empty" v-if="!report">
      <ListChecks />
      <strong>{{ busy ? '正在核验内置样例…' : '离线评测中心' }}</strong>
      <span>调用图现场分析 · Juliet 归档核对 · Agent 协议测试</span>
      <span>点击右上角「运行评测」。不读取当前项目，不连接模型。</span>
    </div>
    <template v-else>
      <div class="header">
        <ListChecks />离线评测
        <strong :class="{ bad: !report.passed }">{{ report.passed ? '全部通过' : '存在失败项' }}</strong>
        <div class="grow"></div>
        Java {{ report.java }} · {{ (report.elapsedMs / 1000).toFixed(2) }} s ·
        {{ new Date(report.createdAt).toLocaleTimeString() }}
        <button @click="$emit('export')"><Download />导出 JSON</button>
      </div>
      <div class="suites">
        <button
          v-for="([title, mode], key) in suites"
          :key="key"
          :class="{ chosen: active === key }"
          @click="select(key)"
        >
          <span
            >{{ title }}<small>{{ mode }}</small></span
          >
          <strong :class="{ bad: report[key].failed }"
            >{{ report[key].total - report[key].failed }} / {{ report[key].total }}</strong
          >
        </button>
      </div>
      <p>{{ suites[active][2] }}</p>
      <div v-if="active === 'evidence' && evidence" class="stats">
        <span
          >条件匹配 <b>{{ evidence.matched }}</b></span
        >
        <span
          >沿路径排除 <b>{{ evidence.excluded }}</b></span
        >
        <span
          >未判定 <b>{{ evidence.inconclusive }}</b></span
        >
        <span
          >无路径对照 <b>{{ evidence.controls }}</b></span
        >
        <span
          >误判 <b :class="{ bad: evidence.wrong }">{{ evidence.wrong }}</b></span
        >
      </div>
      <div class="case-filter">
        <Search /><input v-model="query" placeholder="筛选用例、预期或实际结果" class="grow" />
        <label><input type="checkbox" v-model="failedOnly" />仅失败</label>{{ rows.length }} 项
      </div>
      <div class="trace" :key="active">
        <table v-if="rows.length">
          <thead>
            <tr>
              <th>用例</th>
              <th>预期</th>
              <th>实际</th>
              <th>核对</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="row.name">
              <td>{{ row.name }}</td>
              <td>{{ row.expected }}</td>
              <td>{{ row.actual }}</td>
              <td>
                <Check v-if="row.pass" class="ok" aria-label="通过" /><X
                  v-else
                  class="bad"
                  aria-label="失败"
                />
              </td>
            </tr>
          </tbody>
        </table>
        <div v-else class="empty">{{ failedOnly && !query ? '本组没有失败项' : '无匹配项' }}</div>
      </div>
    </template>
  </section>
</template>
<style scoped>
.benchmark {
  padding: 16px 20px 0;
  gap: 14px;
  overflow: auto;
}
.header,
.case-filter,
.stats,
label {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--dim);
}
.header {
  font-size: 13px;
}
strong,
.ok {
  color: var(--green);
}
.bad {
  color: var(--danger);
}
.suites,
.stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
}
.stats {
  grid-template-columns: repeat(5, 1fr);
  background: var(--surface);
  padding: 12px;
}
.stats b {
  color: var(--text);
  margin-left: 6px;
}
.suites button {
  justify-content: space-between;
  padding: 12px;
  height: auto;
  border: 1px solid var(--line);
  background: var(--surface);
  font-weight: 600;
}
.suites button:hover {
  border-color: var(--blue);
}
.suites .chosen {
  background: var(--tint);
  border-color: var(--blue);
}
.suites small {
  display: block;
  text-align: left;
  color: var(--dim);
  margin-top: 4px;
  font-weight: 400;
}
.suites strong {
  font-size: 15px;
}
p {
  margin: 0;
  line-height: 1.6;
  color: var(--dim);
}
.case-filter input.grow {
  min-width: 200px;
  max-width: 480px;
}
.trace {
  padding: 0;
  min-height: 140px;
}
table {
  width: 100%;
  table-layout: fixed;
}
th,
td {
  text-align: left;
  padding: 8px;
  overflow-wrap: anywhere;
}
th {
  position: sticky;
  top: 0;
  background: var(--surface);
}
th:first-child {
  width: 43%;
}
th:nth-child(2) {
  width: 24%;
}
th:last-child {
  width: 9%;
}
tbody tr:hover {
  background: var(--surface);
}
</style>
