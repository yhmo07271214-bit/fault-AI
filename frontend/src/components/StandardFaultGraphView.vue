<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { mapFaultDraftToGraphWithTiming, type FaultDraftGraphEdge, type FaultDraftGraphNode } from '../graph/faultDraftGraphMapper'
import { aggregateReviewTasks, type ReviewTask } from '../review/reviewTaskAggregator'
import type { Evidence, FaultIsolationDraft, FaultXmlGenerationStatus } from '../types/fault'
import type { FaultGraphSelection } from './workbench/faultSelection'

type Viewport = { x: number; y: number; zoom: number }
type DragState = { pointerId: number; startX: number; startY: number; originX: number; originY: number; nodeId?: string } | null

const MIN_ZOOM = .35
const MAX_ZOOM = 1.8
const FIT_PADDING = 48
const props = withDefaults(defineProps<{ draft: FaultIsolationDraft; xmlStatus?: FaultXmlGenerationStatus; xmlGenerating?: boolean; xmlEnabled?: boolean }>(), { xmlStatus: 'NOT_GENERATED', xmlGenerating: false, xmlEnabled: true })
const emit = defineEmits<{ highlight: [evidence: Evidence[]]; selectionChange: [selection: FaultGraphSelection | null]; generateXml: []; viewXml: []; canvasRendered: [timing: { graphMappingMs: number; graphLayoutMs: number }] }>()
const graphPerformance = ref({ graphMappingMs: 0, graphLayoutMs: 0 })
const graph = computed(() => {
  const measured = mapFaultDraftToGraphWithTiming(props.draft)
  graphPerformance.value = { graphMappingMs: measured.graphMappingMs, graphLayoutMs: measured.graphLayoutMs }
  return measured.graph
})
const reviewTasks = computed(() => aggregateReviewTasks(props.draft))
const selected = ref<FaultGraphSelection | null>(null)
const viewportElement = ref<HTMLElement | null>(null)
const viewport = ref<Viewport>({ x: 0, y: 0, zoom: 1 })
const layoutOverrides = ref<Record<string, { x: number; y: number }>>({})
const dragState = ref<DragState>(null)
const activeReviewIndex = ref(-1)
const reviewListOpen = ref(false)
const displayNodes = computed(() => graph.value.nodes.map((node) => ({ ...node, ...layoutOverrides.value[node.id] })))
const displayNodesById = computed(() => new Map(displayNodes.value.map((node) => [node.id, node])))
const zoomPercent = computed(() => `${Math.round(viewport.value.zoom * 100)}%`)
const activeReviewLabel = computed(() => activeReviewIndex.value >= 0 ? `${activeReviewIndex.value + 1} / ${reviewTasks.value.length}` : `0 / ${reviewTasks.value.length}`)
const canGenerateXml = computed(() => props.draft.status === 'READY' && reviewTasks.value.length === 0)
const xmlButtonTitle = computed(() => canGenerateXml.value ? '确认标准 Fault 流程图无误后生成最终 XML。' : `当前仍有 ${reviewTasks.value.length} 项待复核，请先完成流程确认。`)

function clampZoom(zoom: number) { return Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, zoom)) }
function selectNode(node: FaultDraftGraphNode) { selected.value = { type: 'node', value: node }; emit('highlight', node.sourceRefs); emit('selectionChange', selected.value) }
function selectEdge(edge: FaultDraftGraphEdge) { selected.value = { type: 'edge', value: edge }; emit('highlight', edge.sourceRefs); emit('selectionChange', selected.value) }
function edgeSlot(edge: FaultDraftGraphEdge, side: 'from' | 'to') {
  const nodeId = side === 'from' ? edge.from : edge.to
  const peers = graph.value.edges.filter((item) => (side === 'from' ? item.from : item.to) === nodeId).sort((left, right) => left.id.localeCompare(right.id))
  return (peers.findIndex((item) => item.id === edge.id) - (peers.length - 1) / 2) * 20
}
function path(edge: FaultDraftGraphEdge) {
  const from = displayNodesById.value.get(edge.from)!; const to = displayNodesById.value.get(edge.to)!
  const startX = from.x + edgeSlot(edge, 'from'); const startY = from.y + (from.kind === 'question' ? 55 : 47)
  const endX = to.x + edgeSlot(edge, 'to'); const endY = to.y - (to.kind === 'question' ? 55 : 47)
  if (edge.backEdge) {
    const routeOffset = 38 + Math.floor(edge.backRoute / 2) * 34
    const routeX = edge.backRoute % 2 === 0 ? routeOffset : graph.value.width - routeOffset
    return `M ${startX} ${startY} C ${routeX} ${startY + 62}, ${routeX} ${endY - 62}, ${endX} ${endY}`
  }
  const bend = Math.max(42, (endY - startY) / 2)
  return `M ${startX} ${startY} C ${startX} ${startY + bend}, ${endX} ${endY - bend}, ${endX} ${endY}`
}
function labelPosition(edge: FaultDraftGraphEdge) {
  const from = displayNodesById.value.get(edge.from)!; const to = displayNodesById.value.get(edge.to)!
  if (edge.backEdge) {
    const routeOffset = 38 + Math.floor(edge.backRoute / 2) * 34
    return { x: edge.backRoute % 2 === 0 ? routeOffset : graph.value.width - routeOffset, y: (from.y + to.y) / 2 }
  }
  return { x: (from.x + to.x) / 2 + edgeSlot(edge, 'from') * .45, y: (from.y + to.y) / 2 }
}
function labelWidth(edge: FaultDraftGraphEdge) { return Math.max(34, edge.label.length * 8 + (edge.reviewStatus === 'REVIEW_REQUIRED' ? 30 : 18)) }
function fitView() {
  const element = viewportElement.value
  if (!element) return
  const zoom = clampZoom(Math.min((element.clientWidth - FIT_PADDING * 2) / graph.value.width, (element.clientHeight - FIT_PADDING * 2) / graph.value.height))
  viewport.value = { zoom, x: (element.clientWidth - graph.value.width * zoom) / 2, y: (element.clientHeight - graph.value.height * zoom) / 2 }
}
function actualSize() {
  const element = viewportElement.value
  if (!element) return
  viewport.value = { zoom: 1, x: Math.max(24, (element.clientWidth - graph.value.width) / 2), y: 30 }
}
function zoomAround(nextZoom: number, clientX: number, clientY: number) {
  const current = viewport.value; const ratio = nextZoom / current.zoom
  viewport.value = { zoom: nextZoom, x: clientX - (clientX - current.x) * ratio, y: clientY - (clientY - current.y) * ratio }
}
function adjustZoom(delta: number) {
  const element = viewportElement.value
  if (element) zoomAround(clampZoom(viewport.value.zoom + delta), element.clientWidth / 2, element.clientHeight / 2)
}
function onWheel(event: WheelEvent) {
  event.preventDefault(); const rect = viewportElement.value?.getBoundingClientRect()
  if (rect) zoomAround(clampZoom(viewport.value.zoom + (event.deltaY < 0 ? .1 : -.1)), event.clientX - rect.left, event.clientY - rect.top)
}
function autoLayout() { layoutOverrides.value = {}; selected.value = null; emit('selectionChange', null); nextTick(fitView) }
function startPan(event: PointerEvent) {
  if (event.button !== 0 || dragState.value) return
  const target = event.currentTarget as HTMLElement; target.setPointerCapture(event.pointerId)
  dragState.value = { pointerId: event.pointerId, startX: event.clientX, startY: event.clientY, originX: viewport.value.x, originY: viewport.value.y }
}
function startNodeDrag(event: PointerEvent, node: FaultDraftGraphNode) {
  if (event.button !== 0) return
  const target = event.currentTarget as HTMLElement; target.setPointerCapture(event.pointerId)
  dragState.value = { pointerId: event.pointerId, startX: event.clientX, startY: event.clientY, originX: node.x, originY: node.y, nodeId: node.id }
}
function movePointer(event: PointerEvent) {
  const current = dragState.value
  if (!current || current.pointerId !== event.pointerId) return
  const deltaX = event.clientX - current.startX; const deltaY = event.clientY - current.startY
  if (current.nodeId) { layoutOverrides.value = { ...layoutOverrides.value, [current.nodeId]: { x: current.originX + deltaX / viewport.value.zoom, y: current.originY + deltaY / viewport.value.zoom } }; return }
  viewport.value = { ...viewport.value, x: current.originX + deltaX, y: current.originY + deltaY }
}
function stopPointer(event: PointerEvent) { if (dragState.value?.pointerId === event.pointerId) dragState.value = null }
function reviewSelection(task: ReviewTask): FaultGraphSelection | null {
  if (task.targetType === 'BRANCH') {
    const key = task.targetBranchKey === '0' ? 'YES' : task.targetBranchKey === '1' ? 'NO' : `CHOICE::${task.targetBranchKey}`
    const edge = graph.value.edges.find((item) => item.id === `EDGE::BRANCH::${task.targetStepId}::${key}`)
    return edge ? { type: 'edge', value: edge } : null
  }
  const node = displayNodes.value.find((item) => item.id === `Q::${task.targetStepId}`) ?? displayNodes.value.find((item) => item.belongToStepId === task.targetStepId)
  return node ? { type: 'node', value: node } : null
}
function focusSelection(selection: FaultGraphSelection) {
  const element = viewportElement.value; if (!element) return
  const point = selection.type === 'node'
    ? { x: selection.value.x, y: selection.value.y }
    : (() => {
        const from = displayNodesById.value.get(selection.value.from); const to = displayNodesById.value.get(selection.value.to)
        return from && to ? { x: (from.x + to.x) / 2, y: (from.y + to.y) / 2 } : null
      })()
  if (!point) return
  const zoom = Math.max(viewport.value.zoom, .72)
  viewport.value = { zoom, x: element.clientWidth / 2 - point.x * zoom, y: element.clientHeight / 2 - point.y * zoom }
}
function selectReview(index: number) {
  const task = reviewTasks.value[index]; if (!task) return
  activeReviewIndex.value = index; const selection = reviewSelection(task); if (!selection) return
  selected.value = selection; emit('selectionChange', selection); emit('highlight', task.sourceRefs); focusSelection(selection); reviewListOpen.value = false
}
function navigateReview(direction: number) {
  if (!reviewTasks.value.length) return
  selectReview(activeReviewIndex.value < 0 ? (direction > 0 ? 0 : reviewTasks.value.length - 1) : (activeReviewIndex.value + direction + reviewTasks.value.length) % reviewTasks.value.length)
}
watch(() => props.draft, () => { layoutOverrides.value = {}; selected.value = null; activeReviewIndex.value = -1; nextTick(fitView) }, { immediate: true })
onMounted(() => nextTick(() => { fitView(); nextTick(() => emit('canvasRendered', graphPerformance.value)) }))
</script>

<template>
  <section class="standard-fault-view">
    <div class="fault-canvas-toolbar">
      <p class="fault-summary">标准 Fault 流程已生成 · <strong>{{ draft.status }}</strong><span>Steps: {{ draft.isolationSteps.length }} · Ends: {{ draft.procedureEnds.length }} · 待复核: {{ reviewTasks.length }}</span></p>
      <div class="fault-view-actions" aria-label="画布视图工具"><button type="button" @click="fitView">适应画布</button><button type="button" @click="actualSize">实际大小</button><button type="button" aria-label="缩小" @click="adjustZoom(-.1)">−</button><output>{{ zoomPercent }}</output><button type="button" aria-label="放大" @click="adjustZoom(.1)">+</button><button type="button" @click="autoLayout">自动布局</button><template v-if="xmlEnabled"><span v-if="xmlStatus === 'GENERATED'" class="xml-ready-status">✓ XML 已生成</span><button class="xml-output-action" :class="{ generated: xmlStatus === 'GENERATED' }" type="button" :disabled="xmlGenerating || (xmlStatus !== 'GENERATED' && !canGenerateXml)" :title="xmlGenerating ? '正在生成最终 XML…' : xmlButtonTitle" @click="xmlStatus === 'GENERATED' ? emit('viewXml') : emit('generateXml')">{{ xmlGenerating ? '生成中…' : xmlStatus === 'GENERATED' ? '查看最终 XML' : '生成最终 XML' }}</button></template></div>
      <div v-if="reviewTasks.length" class="review-navigation"><button type="button" class="review-trigger" @click="reviewListOpen = !reviewListOpen">待复核 {{ reviewTasks.length }}</button><button type="button" aria-label="上一项复核任务" @click="navigateReview(-1)">‹</button><span>{{ activeReviewLabel }}</span><button type="button" aria-label="下一项复核任务" @click="navigateReview(1)">›</button><div v-if="reviewListOpen" class="review-popover"><strong>待复核任务</strong><button v-for="(task, index) in reviewTasks" :key="task.id" type="button" :class="{ active: activeReviewIndex === index }" @click="selectReview(index)"><b>{{ index + 1 }}. {{ task.targetType === 'BRANCH' ? '分支' : '步骤' }}</b><span>{{ task.summary }}</span></button></div></div>
    </div>
    <div ref="viewportElement" class="fault-graph-wrap fault-canvas" @wheel="onWheel" @pointerdown="startPan" @pointermove="movePointer" @pointerup="stopPointer" @pointercancel="stopPointer">
      <div class="fault-graph-scene" :style="{ width: `${graph.width}px`, height: `${graph.height}px`, transform: `translate(${viewport.x}px, ${viewport.y}px) scale(${viewport.zoom})` }">
        <div class="fault-graph" :style="{ width: `${graph.width}px`, height: `${graph.height}px` }">
          <svg class="graph-lines" :width="graph.width" :height="graph.height" aria-hidden="true"><defs><marker id="fault-draft-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M 0 0 L 10 5 L 0 10 z" fill="#64748b" /></marker></defs><g v-for="edge in graph.edges" :key="edge.id" class="fault-graph-edge" :class="{ review: edge.reviewStatus === 'REVIEW_REQUIRED', back: edge.backEdge, selected: selected?.type === 'edge' && selected.value.id === edge.id }" @pointerdown.stop @click.stop="selectEdge(edge)"><path :d="path(edge)" marker-end="url(#fault-draft-arrow)" /><g v-if="edge.label" class="fault-edge-label"><rect :x="labelPosition(edge).x - labelWidth(edge) / 2" :y="labelPosition(edge).y - 11" :width="labelWidth(edge)" height="22" rx="4" /><text :x="labelPosition(edge).x" :y="labelPosition(edge).y + 4">{{ edge.label }}{{ edge.reviewStatus === 'REVIEW_REQUIRED' ? ' ⚠' : '' }}</text></g></g></svg>
          <button v-for="node in displayNodes" :key="node.id" class="fault-graph-node" :class="[node.kind, { review: node.reviewStatus === 'REVIEW_REQUIRED', selected: selected?.type === 'node' && selected.value.id === node.id }]" type="button" :style="{ left: `${node.x - 94}px`, top: `${node.y - 45}px` }" @pointerdown.stop="startNodeDrag($event, node)" @click="selectNode(node)"><strong>{{ node.title }}<em v-if="node.reviewStatus === 'REVIEW_REQUIRED'">⚠</em></strong><span>{{ node.detail }}</span></button>
        </div>
      </div>
    </div>
  </section>
</template>
