<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { mapFaultDraftToGraphWithTiming, type FaultDraftGraph, type FaultDraftGraphEdge, type FaultDraftGraphNode } from '../graph/faultDraftGraphMapper'
import { layoutFaultGraphWithElk } from '../graph/faultGraphElkLayout'
import { faultNodeGeometry } from '../graph/faultGraphGeometry'
import { branchLabelPoint, manualVisualRoute } from '../graph/faultGraphVisualRouter'
import { aggregateReviewTasks, type ReviewTask } from '../review/reviewTaskAggregator'
import type { Evidence, FaultIsolationDraft, FaultXmlGenerationStatus } from '../types/fault'
import type { FaultGraphSelection } from './workbench/faultSelection'
import type { FaultEditorIdentityState, FaultEditorPlacementState } from '../editor/faultEditorIdentity'
import type { EditorValidationResult } from '../editor/faultEditorValidation'
import type { FaultComponentDrop, FaultComponentKind } from '../editor/faultEditorStructure'
import type { BranchTarget } from '../editor/faultEditorBranches'
import FaultComponentPalette from './workbench/FaultComponentPalette.vue'

type Viewport = { x: number; y: number; zoom: number }
type DragState = { pointerId: number; startX: number; startY: number; originX: number; originY: number; nodeId?: string } | null
type GraphBounds = { minX: number; minY: number; maxX: number; maxY: number; width: number; height: number }
type ConnectionState = { branchId: string; source: { x: number; y: number }; pointer: { x: number; y: number } } | null

const MIN_ZOOM = .35
const MAX_ZOOM = 1.8
const FIT_PADDING = 48
const DISPLAY_BOUNDS_PADDING = 64
const props = withDefaults(defineProps<{ draft: FaultIsolationDraft; identities?: FaultEditorIdentityState; placements?: FaultEditorPlacementState; editorValidation?: EditorValidationResult; selection?: FaultGraphSelection | null; selectionRevision?: number; autoSelectNodeId?: string | null; autoSelectRevision?: number; reviewFocusTask?: ReviewTask | null; reviewFocusRevision?: number; sessionKey?: number; editing?: boolean; dirty?: boolean; canUndo?: boolean; canRedo?: boolean; xmlStatus?: FaultXmlGenerationStatus; xmlGenerating?: boolean; xmlEnabled?: boolean }>(), { identities: undefined, placements: undefined, editorValidation: undefined, selection: null, selectionRevision: 0, autoSelectNodeId: null, autoSelectRevision: 0, reviewFocusTask: null, reviewFocusRevision: 0, sessionKey: 0, editing: false, dirty: false, canUndo: false, canRedo: false, xmlStatus: 'NOT_GENERATED', xmlGenerating: false, xmlEnabled: true })
const emit = defineEmits<{ highlight: [evidence: Evidence[]]; selectionChange: [selection: FaultGraphSelection | null]; reviewSelected: [task: ReviewTask]; componentDrop: [drop: FaultComponentDrop]; branchConnect: [payload: { branchId: string; target: BranchTarget }]; deleteSelection: [selection: FaultGraphSelection]; enterEdit: []; exitEdit: []; undo: []; redo: []; resetDraft: []; generateXml: []; viewXml: []; canvasRendered: [timing: { graphMappingMs: number; graphLayoutMs: number }] }>()
const graphPerformance = ref({ graphMappingMs: 0, graphLayoutMs: 0 })
const graph = ref<FaultDraftGraph>(mapFaultDraftToGraphWithTiming(props.draft, props.identities).graph)
const layoutLoading = ref(false)
let layoutToken = 0
const reviewTasks = computed(() => aggregateReviewTasks(props.draft))
const visibleComponentCounts = computed(() => ({
  action: displayNodes.value.filter((node) => node.kind === 'action').length,
  question: displayNodes.value.filter((node) => node.kind === 'question').length,
  end: displayNodes.value.filter((node) => node.kind === 'end').length,
  branch: displayEdges.value.filter((edge) => edge.kind === 'branch').length,
}))
const selected = ref<FaultGraphSelection | null>(null)
const viewportElement = ref<HTMLElement | null>(null)
const viewport = ref<Viewport>({ x: 0, y: 0, zoom: 1 })
const layoutOverrides = ref<Record<string, { x: number; y: number }>>({})
const dragState = ref<DragState>(null)
const activeReviewIndex = ref(-1)
const reviewListOpen = ref(false)
const connecting = ref<ConnectionState>(null)
const displayNodes = computed(() => graph.value.nodes.map((node) => ({ ...node, ...layoutOverrides.value[node.id] })))
const displayEdges = computed(() => graph.value.edges.map((edge) => {
  const routePoints = !hasLayoutOverride(edge) && edge.routePoints?.length
    ? edge.routePoints
    : manualVisualRoute(edge, displayNodes.value, graph.value.edges)
  return { ...edge, routePoints, labelPoint: edge.label ? (!hasLayoutOverride(edge) && edge.labelPoint ? edge.labelPoint : branchLabelPoint(routePoints, routePoints[0])) : undefined }
}))
const displayEdgesById = computed(() => new Map(displayEdges.value.map((edge) => [edge.id, edge])))
const zoomPercent = computed(() => `${Math.round(viewport.value.zoom * 100)}%`)
const activeReviewLabel = computed(() => activeReviewIndex.value >= 0 ? `${activeReviewIndex.value + 1} / ${reviewTasks.value.length}` : `0 / ${reviewTasks.value.length}`)
const canGenerateXml = computed(() => reviewTasks.value.length === 0 && (props.editorValidation?.validForXml ?? true))
const xmlButtonTitle = computed(() => canGenerateXml.value ? '确认标准 Fault 流程图无误后生成最终 XML。' : props.editorValidation && !props.editorValidation.validForXml ? '当前流程存在未完成结构，请完善后再生成 XML。' : `当前仍有 ${reviewTasks.value.length} 项待复核，请先完成流程确认。`)
const branchHandles = computed(() => {
  if (!props.editing || selected.value?.type !== 'node' || selected.value.value.kind !== 'question') return []
  const node = displayNodes.value.find((item) => item.id === selected.value?.value.id); if (!node) return []
  const step = props.draft.isolationSteps.find((item) => item.id === node.belongToStepId); const questionId = node.questionEditorId
  if (!step?.answer || !questionId) return []
  const branchIds = props.identities?.questionBranchIds[questionId] ?? []
  const count = step.answer.type === 'YES_NO' ? 2 : step.answer.choices.length
  return Array.from({ length: count }, (_, index) => {
    const branchId = branchIds[index]; if (!branchId) return null
    const edge = displayEdges.value.find((item) => item.branchId === branchId)
    const offset = (index - (count - 1) / 2) * 26
    return { branchId, label: step.answer!.type === 'YES_NO' ? (index === 0 ? 'Yes' : 'No') : step.answer!.choices[index].sourceCondition || `Choice ${index + 1}`, x: edge?.sourceAnchor?.x ?? node.x + offset, y: edge?.sourceAnchor?.y ?? node.y + faultNodeGeometry(node.kind).height / 2 }
  }).filter((item): item is { branchId: string; label: string; x: number; y: number } => Boolean(item))
})
const displayBounds = computed<GraphBounds>(() => {
  const points: Array<{ x: number; y: number }> = []
  displayNodes.value.forEach((node) => {
    const geometry = faultNodeGeometry(node.kind)
    points.push({ x: node.x - geometry.width / 2, y: node.y - geometry.height / 2 }, { x: node.x + geometry.width / 2, y: node.y + geometry.height / 2 })
  })
  displayEdges.value.forEach((edge) => {
    points.push(...edge.routePoints)
    if (edge.label && edge.labelPoint) {
      const halfWidth = labelWidth(edge) / 2
      points.push({ x: edge.labelPoint.x - halfWidth, y: edge.labelPoint.y - 12 }, { x: edge.labelPoint.x + halfWidth, y: edge.labelPoint.y + 12 })
    }
  })
  if (!points.length) return { minX: 0, minY: 0, maxX: graph.value.width, maxY: graph.value.height, width: graph.value.width, height: graph.value.height }
  const minX = Math.min(...points.map((point) => point.x)) - DISPLAY_BOUNDS_PADDING
  const minY = Math.min(...points.map((point) => point.y)) - DISPLAY_BOUNDS_PADDING
  const maxX = Math.max(...points.map((point) => point.x)) + DISPLAY_BOUNDS_PADDING
  const maxY = Math.max(...points.map((point) => point.y)) + DISPLAY_BOUNDS_PADDING
  return { minX, minY, maxX, maxY, width: maxX - minX, height: maxY - minY }
})

async function loadGraph(shouldFit: boolean) {
  const token = ++layoutToken
  const measured = mapFaultDraftToGraphWithTiming(props.draft, props.identities)
  // Render the deterministic mapper immediately; ELK then replaces it with the
  // complete port-aware layout, including graphs that contain real feedback loops.
  graph.value = measured.graph
  autoSelectCreatedNode()
  reconcileGraphState()
  graphPerformance.value = { graphMappingMs: measured.graphMappingMs, graphLayoutMs: measured.graphLayoutMs }
  layoutLoading.value = true
  try {
    const laidOut = await layoutFaultGraphWithElk(measured.graph, props.draft.entryStepId)
    if (token !== layoutToken) return
    graph.value = laidOut.graph
    autoSelectCreatedNode()
    reconcileGraphState()
    graphPerformance.value = { graphMappingMs: measured.graphMappingMs, graphLayoutMs: laidOut.graphLayoutMs }
  } catch {
    // The existing deterministic mapper is intentionally retained as a safe UI fallback.
  } finally {
    if (token === layoutToken) {
      layoutLoading.value = false
      await nextTick()
      if (shouldFit) applyInitialReadableView()
      emit('canvasRendered', graphPerformance.value)
    }
  }
}

function clampZoom(zoom: number) { return Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, zoom)) }
function selectNode(node: FaultDraftGraphNode) { selected.value = { type: 'node', value: node }; emit('highlight', node.sourceRefs); emit('selectionChange', selected.value) }
function autoSelectCreatedNode() {
  const node = props.autoSelectNodeId ? graph.value.nodes.find((item) => item.id === props.autoSelectNodeId) : undefined
  if (node) { selectNode(node); return }
  const edge = props.autoSelectNodeId ? graph.value.edges.find((item) => item.id === props.autoSelectNodeId) : undefined
  if (edge) selectEdge(edge)
}
function selectEdge(edge: FaultDraftGraphEdge) { selected.value = { type: 'edge', value: edge }; emit('highlight', edge.sourceRefs); emit('selectionChange', selected.value) }
function hasLayoutOverride(edge: FaultDraftGraphEdge) { return Boolean(layoutOverrides.value[edge.from] || layoutOverrides.value[edge.to]) }
function path(edge: FaultDraftGraphEdge) {
  return orthogonalPath(edge.routePoints ?? [])
}
function labelPosition(edge: FaultDraftGraphEdge) {
  return edge.labelPoint ?? branchLabelPoint(edge.routePoints ?? [])
}
function orthogonalPath(points: Array<{ x: number; y: number }>) {
  const compact = points.filter((point, index) => index === 0 || point.x !== points[index - 1].x || point.y !== points[index - 1].y)
  return compact.map((point, index) => `${index ? 'L' : 'M'} ${point.x} ${point.y}`).join(' ')
}
function labelWidth(edge: FaultDraftGraphEdge) { return Math.max(34, edge.label.length * 8 + (edge.reviewStatus === 'REVIEW_REQUIRED' ? 30 : 18)) }
function nodeStyle(node: FaultDraftGraphNode) {
  const geometry = faultNodeGeometry(node.kind)
  return { left: `${node.x - geometry.width / 2}px`, top: `${node.y - geometry.height / 2}px`, width: `${geometry.width}px`, minHeight: `${geometry.height}px` }
}
function fitView() {
  const element = viewportElement.value
  if (!element) return
  const bounds = displayBounds.value
  const zoom = clampZoom(Math.min((element.clientWidth - FIT_PADDING * 2) / bounds.width, (element.clientHeight - FIT_PADDING * 2) / bounds.height))
  viewport.value = { zoom, x: (element.clientWidth - bounds.width * zoom) / 2 - bounds.minX * zoom, y: (element.clientHeight - bounds.height * zoom) / 2 - bounds.minY * zoom }
}
function applyInitialReadableView() {
  const element = viewportElement.value
  if (!element) return
  const bounds = displayBounds.value
  const fullFitZoom = Math.min((element.clientWidth - FIT_PADDING * 2) / bounds.width, (element.clientHeight - FIT_PADDING * 2) / bounds.height)
  if (fullFitZoom >= .72) { fitView(); return }
  const entry = displayNodes.value.find((node) => node.belongToStepId === props.draft.entryStepId && node.isStepEntry)
    ?? displayNodes.value.find((node) => node.belongToStepId === props.draft.entryStepId)
  const zoom = .72
  if (!entry) { viewport.value = { zoom, x: (element.clientWidth - bounds.width * zoom) / 2 - bounds.minX * zoom, y: 88 - bounds.minY * zoom }; return }
  viewport.value = { zoom, x: element.clientWidth / 2 - entry.x * zoom, y: 86 - entry.y * zoom }
}
function actualSize() {
  const element = viewportElement.value
  if (!element) return
  const bounds = displayBounds.value
  viewport.value = { zoom: 1, x: (element.clientWidth - bounds.width) / 2 - bounds.minX, y: (element.clientHeight - bounds.height) / 2 - bounds.minY }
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
function autoLayout() { layoutOverrides.value = {}; selected.value = null; emit('selectionChange', null); nextTick(applyInitialReadableView) }
function toggleEditing() { if (props.editing) emit('exitEdit'); else emit('enterEdit') }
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
  if (connecting.value) { connecting.value = { ...connecting.value, pointer: toWorldPoint(event.clientX, event.clientY) }; return }
  if (current.nodeId) { layoutOverrides.value = { ...layoutOverrides.value, [current.nodeId]: { x: current.originX + deltaX / viewport.value.zoom, y: current.originY + deltaY / viewport.value.zoom } }; return }
  viewport.value = { ...viewport.value, x: current.originX + deltaX, y: current.originY + deltaY }
}
function stopPointer(event: PointerEvent) { if (dragState.value?.pointerId === event.pointerId) dragState.value = null }
function startConnection(event: PointerEvent, handle: { branchId: string; x: number; y: number }) {
  if (!props.editing) return
  const target = event.currentTarget as HTMLElement; target.setPointerCapture(event.pointerId)
  dragState.value = { pointerId: event.pointerId, startX: event.clientX, startY: event.clientY, originX: 0, originY: 0 }
  connecting.value = { branchId: handle.branchId, source: { x: handle.x, y: handle.y }, pointer: toWorldPoint(event.clientX, event.clientY) }
}
function finishPointer(event: PointerEvent) {
  const connection = connecting.value
  if (!connection || dragState.value?.pointerId !== event.pointerId) { stopPointer(event); return }
  const point = toWorldPoint(event.clientX, event.clientY); const target = displayNodes.value.find((node) => containsPoint(node, point))
  connecting.value = null; dragState.value = null
  if (!target || target.kind === 'unresolved-placeholder') return
  emit('branchConnect', { branchId: connection.branchId, target: { nodeId: target.id, kind: target.kind, stepId: target.belongToStepId, endId: target.endId ?? null, isStepEntry: Boolean(target.isStepEntry) } })
}
function toWorldPoint(clientX: number, clientY: number) { const rect = viewportElement.value?.getBoundingClientRect(); return rect ? { x: (clientX - rect.left - viewport.value.x) / viewport.value.zoom, y: (clientY - rect.top - viewport.value.y) / viewport.value.zoom } : { x: 0, y: 0 } }
function containsPoint(node: FaultDraftGraphNode, point: { x: number; y: number }) { const geometry = faultNodeGeometry(node.kind); return point.x >= node.x - geometry.width / 2 && point.x <= node.x + geometry.width / 2 && point.y >= node.y - geometry.height / 2 && point.y <= node.y + geometry.height / 2 }
function onComponentDrop(event: DragEvent) {
  const kind = event.dataTransfer?.getData('application/x-fault-component') as FaultComponentKind
  const element = viewportElement.value; if (!props.editing || !element || !['action', 'question', 'end'].includes(kind)) return
  event.preventDefault(); const rect = element.getBoundingClientRect()
  const point = { x: (event.clientX - rect.left - viewport.value.x) / viewport.value.zoom, y: (event.clientY - rect.top - viewport.value.y) / viewport.value.zoom }
  const hit = [...displayNodes.value].reverse().find((node) => {
    const geometry = faultNodeGeometry(node.kind); return point.x >= node.x - geometry.width / 2 && point.x <= node.x + geometry.width / 2 && point.y >= node.y - geometry.height / 2 && point.y <= node.y + geometry.height / 2
  })
  const drop: FaultComponentDrop = { kind, point }
  if (kind !== 'end' && hit?.belongToStepId) {
    drop.stepId = hit.belongToStepId
    if (kind === 'action' && hit.kind === 'action') { drop.actionIndex = hit.actionIndex; drop.insertAfter = point.y >= hit.y }
  }
  emit('componentDrop', drop)
}
function allowComponentDrop(event: DragEvent) { if (props.editing && event.dataTransfer?.types.includes('application/x-fault-component')) event.preventDefault() }
function reviewSelection(task: ReviewTask): FaultGraphSelection | null {
  if (task.targetType === 'BRANCH') {
    const key = task.targetBranchKey === '0' ? 'YES' : task.targetBranchKey === '1' ? 'NO' : `CHOICE::${task.targetBranchKey}`
    const edge = graph.value.edges.find((item) => item.kind === 'branch' && item.sourceStepId === task.targetStepId && item.branchKey === key)
    return edge ? { type: 'edge', value: edge } : null
  }
  if (!task.targetStepId) return null
  const node = displayNodes.value.find((item) => item.id === `Q::${task.targetStepId}`) ?? displayNodes.value.find((item) => item.belongToStepId === task.targetStepId)
  return node ? { type: 'node', value: node } : null
}
function focusSelection(selection: FaultGraphSelection) {
  const element = viewportElement.value; if (!element) return
  const point = selection.type === 'node'
    ? { x: selection.value.x, y: selection.value.y }
    : (() => {
        return labelPosition(displayEdgesById.value.get(selection.value.id) ?? selection.value)
      })()
  if (!point) return
  const zoom = Math.max(viewport.value.zoom, .72)
  viewport.value = { zoom, x: element.clientWidth / 2 - point.x * zoom, y: element.clientHeight / 2 - point.y * zoom }
}
function selectReview(index: number) {
  const task = reviewTasks.value[index]; if (!task) return
  activeReviewIndex.value = index; const selection = reviewSelection(task)
  if (selection) { selected.value = selection; emit('selectionChange', selection); focusSelection(selection) }
  else { selected.value = null; emit('selectionChange', null) }
  emit('reviewSelected', task); emit('highlight', task.sourceRefs); reviewListOpen.value = false
}
function navigateReview(direction: number) {
  if (!reviewTasks.value.length) return
  selectReview(activeReviewIndex.value < 0 ? (direction > 0 ? 0 : reviewTasks.value.length - 1) : (activeReviewIndex.value + direction + reviewTasks.value.length) % reviewTasks.value.length)
}
function reconcileGraphState() {
  const nodeIds = new Set(graph.value.nodes.map((node) => node.id))
  layoutOverrides.value = Object.fromEntries(Object.entries(layoutOverrides.value).filter(([id]) => nodeIds.has(id)))
  if (!selected.value) return
  const next = selected.value.type === 'node'
    ? graph.value.nodes.find((node) => node.id === selected.value?.value.id)
    : graph.value.edges.find((edge) => edge.id === selected.value?.value.id)
  if (!next) { selected.value = null; emit('selectionChange', null); return }
  selected.value = { type: selected.value.type, value: next } as FaultGraphSelection
  emit('selectionChange', selected.value)
}
let activeSessionKey: number | undefined
let sessionInitialDraft: FaultIsolationDraft | undefined
watch([() => props.selection, () => props.selectionRevision], () => { selected.value = props.selection }, { immediate: true })
watch(() => props.placements?.initialNodePositions, (positions) => {
  if (!positions) return
  layoutOverrides.value = { ...positions, ...layoutOverrides.value }
}, { immediate: true })
watch([() => props.autoSelectNodeId, () => props.autoSelectRevision], autoSelectCreatedNode)
watch([() => props.reviewFocusTask, () => props.reviewFocusRevision], () => {
  const index = props.reviewFocusTask ? reviewTasks.value.findIndex((task) => task.id === props.reviewFocusTask?.id) : -1
  if (index >= 0) selectReview(index)
})
watch(() => props.sessionKey, (sessionKey) => {
  activeSessionKey = sessionKey
  sessionInitialDraft = props.draft
  layoutOverrides.value = {}; selected.value = null; activeReviewIndex.value = -1
  void loadGraph(true)
}, { immediate: true })
watch(() => props.draft, (draft) => {
  if (draft === sessionInitialDraft) { sessionInitialDraft = undefined; return }
  if (activeSessionKey === props.sessionKey) {
    // Business edits (including Branch retargeting) must not make the canvas jump.
    layoutOverrides.value = { ...layoutOverrides.value, ...Object.fromEntries(displayNodes.value.map((node) => [node.id, { x: node.x, y: node.y }])) }
    void loadGraph(false)
  }
})
function isTextEditingTarget(target: EventTarget | null) {
  return target instanceof HTMLElement && Boolean(target.closest('input, textarea, select, [contenteditable="true"], [contenteditable=""]'))
}
function handleKeyboardShortcut(event: KeyboardEvent) {
  if (event.key === 'Escape') { connecting.value = null; return }
  if (!props.editing || (event.key !== 'Delete' && event.key !== 'Backspace') || isTextEditingTarget(event.target) || !selected.value) return
  const selection = selected.value
  const canDeleteNode = selection.type === 'node' && ['action', 'question', 'end'].includes(selection.value.kind)
  const canDeleteBranch = selection.type === 'edge' && selection.value.kind === 'branch'
  if (!canDeleteNode && !canDeleteBranch) return
  event.preventDefault()
  emit('deleteSelection', selection)
}
onMounted(() => { window.addEventListener('keydown', handleKeyboardShortcut); nextTick(applyInitialReadableView) })
onUnmounted(() => window.removeEventListener('keydown', handleKeyboardShortcut))
</script>

<template>
  <section class="standard-fault-view">
    <div class="fault-canvas-toolbar">
      <p class="fault-summary">标准 Fault 流程已生成 · <strong>{{ draft.status }}</strong><span>Action: {{ visibleComponentCounts.action }} · Question: {{ visibleComponentCounts.question }} · End: {{ visibleComponentCounts.end }} · 分支: {{ visibleComponentCounts.branch }} · {{ reviewTasks.length ? `待复核：${reviewTasks.length}` : '复核已完成' }}<template v-if="editorValidation && !editorValidation.validForXml"> · 结构待完善：{{ editorValidation.issues.length }}</template></span></p>
      <div class="fault-view-actions" aria-label="画布视图工具"><button type="button" @click="fitView">适应画布</button><button type="button" @click="actualSize">实际大小</button><button type="button" aria-label="缩小" @click="adjustZoom(-.1)">−</button><output>{{ zoomPercent }}</output><button type="button" aria-label="放大" @click="adjustZoom(.1)">+</button><button type="button" @click="autoLayout">自动布局</button><button type="button" @click="toggleEditing">{{ editing ? '完成校正' : '校正结果' }}</button><template v-if="editing"><span v-if="dirty" class="editor-dirty-status">已人工校正</span><button type="button" :disabled="!canUndo" @click="emit('undo')">撤销</button><button type="button" :disabled="!canRedo" @click="emit('redo')">重做</button><button type="button" :disabled="!dirty" @click="emit('resetDraft')">恢复识别结果</button></template><template v-if="xmlEnabled"><span v-if="xmlStatus === 'GENERATED'" class="xml-ready-status">✓ XML 已生成</span><span v-else-if="xmlStatus === 'STALE'" class="editor-dirty-status">XML 待重新生成</span><button class="xml-output-action" :class="{ generated: xmlStatus === 'GENERATED' }" type="button" :disabled="xmlGenerating || (xmlStatus !== 'GENERATED' && !canGenerateXml)" :title="xmlGenerating ? '正在生成最终 XML…' : xmlButtonTitle" @click="xmlStatus === 'GENERATED' ? emit('viewXml') : emit('generateXml')">{{ xmlGenerating ? '生成中…' : xmlStatus === 'GENERATED' ? '查看最终 XML' : '生成最终 XML' }}</button></template></div>
      <div v-if="reviewTasks.length" class="review-navigation"><button type="button" class="review-trigger" @click="reviewListOpen = !reviewListOpen">待复核 {{ reviewTasks.length }}</button><button type="button" aria-label="上一项复核任务" @click="navigateReview(-1)">‹</button><span>{{ activeReviewLabel }}</span><button type="button" aria-label="下一项复核任务" @click="navigateReview(1)">›</button><div v-if="reviewListOpen" class="review-popover"><strong>待复核任务</strong><button v-for="(task, index) in reviewTasks" :key="task.id" type="button" :class="{ active: activeReviewIndex === index }" @click="selectReview(index)"><b>{{ index + 1 }}. {{ task.targetType === 'BRANCH' ? '分支' : task.targetType === 'STEP' ? '步骤' : '流程' }}</b><span>{{ task.summary }}</span></button></div></div>
    </div>
    <FaultComponentPalette v-if="editing" />
    <div ref="viewportElement" class="fault-graph-wrap fault-canvas" @dragover="allowComponentDrop" @drop="onComponentDrop" @wheel="onWheel" @pointerdown="startPan" @pointermove="movePointer" @pointerup="finishPointer" @pointercancel="stopPointer">
      <div v-if="layoutLoading" class="fault-layout-loading">标准 Fault 流程布局中…</div>
      <div class="fault-graph-scene" :style="{ width: `${displayBounds.width}px`, height: `${displayBounds.height}px`, transform: `translate(${viewport.x}px, ${viewport.y}px) scale(${viewport.zoom})` }">
        <div class="fault-graph" :style="{ width: `${displayBounds.width}px`, height: `${displayBounds.height}px` }">
          <svg class="graph-lines" :style="{ left: `${displayBounds.minX}px`, top: `${displayBounds.minY}px` }" :width="displayBounds.width" :height="displayBounds.height" :viewBox="`${displayBounds.minX} ${displayBounds.minY} ${displayBounds.width} ${displayBounds.height}`" aria-hidden="true"><defs><marker id="fault-draft-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M 0 0 L 10 5 L 0 10 z" fill="#64748b" /></marker></defs><g v-for="edge in displayEdges" :key="edge.id" class="fault-graph-edge" :class="{ review: edge.reviewStatus === 'REVIEW_REQUIRED', back: edge.backEdge, selected: selected?.type === 'edge' && selected.value.id === edge.id }" @pointerdown.stop @click.stop="selectEdge(edge)"><path :d="path(edge)" marker-end="url(#fault-draft-arrow)" /><g v-if="edge.label" class="fault-edge-label"><rect :x="labelPosition(edge).x - labelWidth(edge) / 2" :y="labelPosition(edge).y - 11" :width="labelWidth(edge)" height="22" rx="4" /><text :x="labelPosition(edge).x" :y="labelPosition(edge).y + 4">{{ edge.label }}{{ edge.reviewStatus === 'REVIEW_REQUIRED' ? ' ⚠' : '' }}</text></g></g><path v-if="connecting" class="branch-connection-preview" :d="`M ${connecting.source.x} ${connecting.source.y} L ${connecting.pointer.x} ${connecting.pointer.y}`" /></svg>
          <button v-for="node in displayNodes" :key="node.id" class="fault-graph-node" :class="[node.kind, { review: node.reviewStatus === 'REVIEW_REQUIRED', selected: selected?.type === 'node' && selected.value.id === node.id }]" type="button" :style="nodeStyle(node)" @pointerdown.stop="startNodeDrag($event, node)" @click="selectNode(node)"><strong>{{ node.title }}<em v-if="node.reviewStatus === 'REVIEW_REQUIRED'">⚠</em></strong><span>{{ node.detail }}</span></button>
          <button v-for="handle in branchHandles" :key="handle.branchId" class="question-branch-handle" type="button" :style="{ left: `${handle.x - 24}px`, top: `${handle.y - 10}px` }" @pointerdown.stop="startConnection($event, handle)">{{ handle.label }}</button>
        </div>
      </div>
    </div>
  </section>
</template>

<style>
.standard-fault-view { position: relative; }
.standard-fault-view > .fault-component-palette { position: absolute; z-index: 5; top: 50px; right: 10px; }
.fault-graph-wrap { overflow: hidden; }
.fault-layout-loading { position: absolute; z-index: 3; top: 10px; left: 50%; transform: translateX(-50%); padding: 5px 10px; color: #1d4ed8; border: 1px solid #bfdbfe; border-radius: 99px; background: rgba(239,246,255,.96); font-size: .76rem; pointer-events: none; }
.graph-lines { position: absolute; inset: auto; overflow: visible; }
.editor-dirty-status { padding: 4px 7px; color: #92400e; border: 1px solid #fcd34d; border-radius: 5px; background: #fffbeb; font-size: .74rem; font-weight: 700; }
.question-branch-handle { position: absolute; z-index: 4; min-width: 34px; padding: 2px 5px; color: #1d4ed8; border: 1px solid #60a5fa; border-radius: 99px; background: #eff6ff; cursor: crosshair; font-size: .66rem; font-weight: 700; }.branch-connection-preview { fill: none; stroke: #2563eb; stroke-width: 2; stroke-dasharray: 5 4; }
</style>
