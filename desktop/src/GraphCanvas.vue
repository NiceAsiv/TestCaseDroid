<script setup lang="ts">
import { computed, ref, onMounted, onUnmounted, nextTick, watch } from 'vue'
import dagre from '@dagrejs/dagre'
import { ZoomIn, ZoomOut, Maximize, ArrowRightLeft, Download, Search } from '@lucide/vue'
import { short, type Graph } from './types'

const props = defineProps<{
  graph: Graph
  chain: string[]
  selected: string
  source: string
  target: string
}>()
const emit = defineEmits<{ select: [id: string]; export: [data: string] }>()
const area = ref<HTMLElement>()
const svg = ref<SVGSVGElement>()
const search = ref('')
const horizontal = ref(false)
const zoom = ref(1)
const x = ref(0),
  y = ref(0)
const w = 166,
  h = 56
const layout = computed(() => {
  const graph = new dagre.graphlib.Graph({ multigraph: true })
  graph.setGraph({
    rankdir: horizontal.value ? 'LR' : 'TB',
    ranksep: horizontal.value ? 68 : 54,
    nodesep: 38,
    marginx: 28,
    marginy: 24,
    ranker: 'longest-path',
  })
  // Bound layout cost independently of the complete analysis/export.
  const nodes = props.graph.nodes.slice(0, 300)
  nodes.forEach((n) => graph.setNode(n.id, { width: w, height: h }))
  const edges = props.graph.edges
    .filter((e) => graph.hasNode(e.source) && graph.hasNode(e.target))
    .slice(0, 650)
  edges.forEach((e, i) => graph.setEdge(e.source, e.target, {}, String(i)))
  if (nodes.length) dagre.layout(graph)
  return {
    width: graph.graph().width || 1,
    height: graph.graph().height || 1,
    nodes: nodes.map((n) => ({ ...n, x: graph.node(n.id).x, y: graph.node(n.id).y })),
    edges: edges.map((e, i) => {
      const pts = graph.edge(e.source, e.target, String(i)).points
      const a = pts[0],
        b = pts[pts.length - 1]
      let d = 'M' + a.x + ',' + a.y
      if (pts.length <= 3 && e.target !== e.source) {
        const cx = (a.x + b.x) / 2,
          cy = (a.y + b.y) / 2
        d += horizontal.value ? ' C' + [cx, a.y, cx, b.y, b.x, b.y] : ' C' + [a.x, cy, b.x, cy, b.x, b.y]
      } else {
        for (let j = 1; j < pts.length - 1; j++) {
          const p = pts[j],
            next = pts[j + 1]
          d += ' Q' + [p.x, p.y, (p.x + next.x) / 2, (p.y + next.y) / 2]
        }
        d += ' L' + [b.x, b.y]
      }
      return { ...e, d }
    }),
  }
})
const active = (a: string, b: string) => props.chain.some((v, i) => v === a && props.chain[i + 1] === b)
function fit() {
  if (!area.value?.clientHeight) return
  const { width, height } = layout.value
  zoom.value = Math.max(
    0.07,
    Math.min(1.18, area.value.clientWidth / width, area.value.clientHeight / height),
  )
  x.value = (area.value.clientWidth - width * zoom.value) / 2
  y.value = (area.value.clientHeight - height * zoom.value) / 2
}
function scale(factor: number, event?: WheelEvent) {
  const rect = area.value!.getBoundingClientRect()
  const px = event ? event.clientX - rect.left : rect.width / 2,
    py = event ? event.clientY - rect.top : rect.height / 2
  const z = Math.max(0.05, Math.min(4, zoom.value * factor))
  x.value = px - ((px - x.value) * z) / zoom.value
  y.value = py - ((py - y.value) * z) / zoom.value
  zoom.value = z
}
function center(id: string) {
  const n = layout.value.nodes.find((n) => n.id === id)
  if (!n || !area.value) return
  zoom.value = Math.max(zoom.value, 0.88)
  x.value = area.value.clientWidth / 2 - n.x * zoom.value
  y.value = area.value.clientHeight / 2 - n.y * zoom.value
}
const matches = computed(() =>
  layout.value.nodes.filter((n) => (n.id + ' ' + n.label).toLowerCase().includes(search.value.toLowerCase())),
)
function find() {
  if (!matches.value.length) return
  const i = matches.value.findIndex((n) => n.id === props.selected)
  const id = matches.value[(i + 1) % matches.value.length].id
  emit('select', id)
  center(id)
}
function drag(e: PointerEvent) {
  if ((e.target as Element).closest('.node,.floating')) return
  area.value!.setPointerCapture(e.pointerId)
}
function move(e: PointerEvent) {
  if (!area.value!.hasPointerCapture(e.pointerId)) return
  x.value += e.movementX
  y.value += e.movementY
}
function save() {
  const copy = svg.value!.cloneNode(true) as SVGSVGElement
  copy.setAttribute('width', String(layout.value.width))
  copy.setAttribute('height', String(layout.value.height))
  copy.querySelector('.scene')!.removeAttribute('transform')
  copy.style.background = '#1e1f22'
  copy.style.fontFamily = 'OPPO Sans, sans-serif'
  emit('export', new XMLSerializer().serializeToString(copy))
}
let observer: ResizeObserver
onMounted(() => {
  observer = new ResizeObserver(fit)
  observer.observe(area.value!)
  fit()
})
onUnmounted(() => observer?.disconnect())
watch(layout, () => nextTick(fit))
defineExpose({ center })
</script>
<template>
  <div
    class="canvas"
    ref="area"
    @wheel.prevent="scale($event.deltaY < 0 ? 1.12 : 1 / 1.12, $event)"
    @pointerdown="drag"
    @pointermove="move"
  >
    <svg ref="svg" width="100%" height="100%">
      <defs>
        <marker
          v-for="k in ['normal', 'path']"
          :id="k"
          :key="k"
          viewBox="0 0 10 10"
          refX="9"
          refY="5"
          markerWidth="7"
          markerHeight="7"
          orient="auto-start-reverse"
        >
          <path d="M0,1 L10,5 L0,9 Z" :fill="k === 'path' ? '#76a5ff' : '#788598'" />
        </marker>
      </defs>
      <g class="scene" :transform="'translate(' + x + ',' + y + ') scale(' + zoom + ')'">
        <path
          v-for="(edge, i) in layout.edges"
          :key="i"
          :d="edge.d"
          fill="none"
          :stroke="active(edge.source, edge.target) ? '#76a5ff' : '#788598'"
          :stroke-width="active(edge.source, edge.target) ? 2.4 : 1.45"
          :marker-end="active(edge.source, edge.target) ? 'url(#path)' : 'url(#normal)'"
        >
          <title>{{ edge.kind }} {{ edge.callSite }}</title>
        </path>
        <g
          v-for="n in layout.nodes"
          :key="n.id"
          class="node"
          @click="emit('select', n.id)"
          :transform="'translate(' + (n.x - w / 2) + ',' + (n.y - h / 2) + ')'"
          :opacity="search && !matches.includes(n) ? 0.35 : 1"
        >
          <title>{{ n.id }}</title>
          <rect
            rx="7"
            :width="w"
            :height="h"
            :fill="n.id === selected ? '#223957' : '#292d33'"
            :stroke="n.id === selected ? '#6b9bff' : chain.includes(n.id) ? '#6090dc' : '#535a65'"
            :stroke-width="n.id === selected ? 2 : 1.1"
          />
          <circle
            cx="16"
            cy="18"
            r="4"
            :fill="
              n.id === target ? '#ff8d8d' : n.id === source ? '#73d59d' : n.recursive ? '#f8bd62' : '#91b7ff'
            "
          />
          <text
            x="28"
            y="22"
            font-size="13"
            font-weight="600"
            fill="#eef2f9"
            :textLength="(n.kind === 'method' ? short(n.id) : n.label).length > 16 ? 128 : undefined"
            lengthAdjust="spacingAndGlyphs"
          >
            {{ (n.kind === 'method' ? short(n.id) : n.label).slice(0, 18)
            }}{{ (n.kind === 'method' ? short(n.id) : n.label).length > 18 ? '…' : '' }}
          </text>
          <text x="13" y="42" font-size="11" fill="#a9b4c6">
            {{
              n.id === source
                ? '入口'
                : n.id === target
                  ? '目标'
                  : n.recursive
                    ? '递归'
                    : n.kind === 'method'
                      ? '方法'
                      : n.kind
            }}
            {{ n.details.sourceLine ? ' · L' + n.details.sourceLine : '' }}
          </text>
          <g v-if="chain.includes(n.id)">
            <circle :cx="w - 10" cy="1" r="10" fill="#3876d9" stroke="#1e1f22" />
            <text :x="w - 10" y="5" font-size="11" text-anchor="middle" fill="white">
              {{ chain.indexOf(n.id) + 1 }}
            </text>
          </g>
        </g>
      </g>
    </svg>
    <div class="floating filter" @pointerdown.stop>
      <Search /><input v-model="search" placeholder="查找节点   ↵" @keydown.enter="find" />
      <small v-if="search">{{ matches.length }}</small>
    </div>
    <div class="floating zoom" @pointerdown.stop>
      <button title="缩小" @click="scale(0.85)"><ZoomOut /></button>
      <small>{{ Math.round(zoom * 100) }}%</small>
      <button title="放大" @click="scale(1.18)"><ZoomIn /></button>
      <button title="适应画布" @click="fit"><Maximize /></button>
      <button title="切换布局" @click="horizontal = !horizontal"><ArrowRightLeft /></button>
      <button title="导出 SVG" @click="save"><Download /></button>
    </div>
    <div class="graph-count">
      {{ graph.nodes.length }} 节点 · {{ graph.edges.length }} 条边
      <span v-if="layout.nodes.length < graph.nodes.length || layout.edges.length < graph.edges.length">
        · 仅显示前 {{ layout.nodes.length }} 节点 / {{ layout.edges.length }} 边</span
      >
    </div>
  </div>
</template>
