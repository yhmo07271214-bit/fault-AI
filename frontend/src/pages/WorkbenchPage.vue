<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import SourcePanel from '../components/workbench/SourcePanel.vue'
import RecognitionStatusBar from '../components/workbench/RecognitionStatusBar.vue'
import FaultInspectorPanel from '../components/workbench/FaultInspectorPanel.vue'
import TechnicalDetailsPanel from '../components/workbench/TechnicalDetailsPanel.vue'
import FinalFaultXmlDrawer from '../components/workbench/FinalFaultXmlDrawer.vue'
import StandardFaultGraphView from '../components/StandardFaultGraphView.vue'
import { parseWord } from '../api/documents'
import { recognizeImage, recognizeSemantic } from '../api/ai'
import { compileFaultXml } from '../api/faultXml'
import { useFaultEditorSession } from '../editor/useFaultEditorSession'
import { applyFaultNodeEdit, type FaultNodeEditCommand } from '../editor/faultDraftNodeResolver'
import { addFaultComponent, deleteFaultComponent, type FaultComponentDrop } from '../editor/faultEditorStructure'
import { validateFaultEditorDraft } from '../editor/faultEditorValidation'
import { addChoice, connectBranch, disconnectBranch, removeChoice, resolveBranch, setQuestionAnswerType, updateChoiceText, type BranchTarget, type EditorAnswerType } from '../editor/faultEditorBranches'
import { resolveReviewTask } from '../editor/reviewResolution'
import { aggregateReviewTasks, type ReviewTask } from '../review/reviewTaskAggregator'
import type { Evidence, FaultXmlCompileResponse, FaultXmlGenerationStatus, ParsedDocument, RecognitionFrontendTiming, RecognitionResponse, VisionRecognitionResponse, VisionSourceRegion } from '../types/fault'
import type { FaultGraphSelection } from '../components/workbench/faultSelection'

type SourceMode = 'word' | 'image'
type RecognitionState = 'IDLE' | 'PARSING' | 'READY_TO_RECOGNIZE' | 'RECOGNIZING' | 'COMPLETED' | 'FAILED'

const input = ref<HTMLInputElement>()
const sourceMode = ref<SourceMode>('word')
const selectedFile = ref<File | null>(null)
const parsedDocument = ref<ParsedDocument | null>(null)
const imageUrl = ref<string | null>(null)
const uploading = ref(false)
const recognizing = ref(false)
const recognition = ref<RecognitionResponse | null>(null)
const visionRecognition = ref<VisionRecognitionResponse | null>(null)
const selectedGraphItem = ref<FaultGraphSelection | null>(null)
const technicalDetailsExpanded = ref(false)
const xmlGenerationStatus = ref<FaultXmlGenerationStatus>('NOT_GENERATED')
const xmlResult = ref<FaultXmlCompileResponse | null>(null)
const xmlDrawerOpen = ref(false)
const xmlGenerating = ref(false)
const frontendTiming = ref<RecognitionFrontendTiming | null>(null)
const highlightedCellIds = ref<string[]>([])
const highlightedRegionIds = ref<string[]>([])
const feedback = ref('')
const error = ref('')
const elapsedSeconds = ref(0)
const editorSession = useFaultEditorSession()
const pendingPropertyEdit = ref(false)
const selectionRevision = ref(0)
const autoSelectNodeId = ref<string | null>(null)
const autoSelectRevision = ref(0)
const activeReviewTask = ref<ReviewTask | null>(null)
const reviewFocusTask = ref<ReviewTask | null>(null)
const reviewFocusRevision = ref(0)
let recognitionTimer: ReturnType<typeof setInterval> | undefined
let frontendRecognitionStartedAt: number | null = null

const fileSize = computed(() => {
  const bytes = selectedFile.value?.size
  return bytes === undefined ? '' : `${(bytes / 1024).toFixed(1)} KB`
})
const recognitionState = computed<RecognitionState>(() => {
  if (error.value) return 'FAILED'
  if (uploading.value) return 'PARSING'
  if (recognizing.value) return 'RECOGNIZING'
  if (recognition.value || visionRecognition.value) return 'COMPLETED'
  if (parsedDocument.value || (sourceMode.value === 'image' && selectedFile.value)) return 'READY_TO_RECOGNIZE'
  return 'IDLE'
})
const statusMessage = computed(() => {
  if (error.value) return error.value
  if (recognizing.value) return sourceMode.value === 'image' ? 'AI 正在理解流程图…' : 'AI 语义识别中…'
  if (uploading.value) return '正在解析原始资料…'
  if (visionRecognition.value) return `图片语义识别完成（${visionRecognition.value.visionSemantic.status}）。${frontendTiming.value?.userPerceivedTotalMs ? ` 总耗时 ${(frontendTiming.value.userPerceivedTotalMs / 1000).toFixed(1)}s` : ''}`
  if (recognition.value) return recognition.value.faultIsolationDraftStatus === 'REVIEW_REQUIRED'
    ? `识别完成，存在需要人工复核的内容。${frontendTiming.value?.userPerceivedTotalMs ? ` 总耗时 ${(frontendTiming.value.userPerceivedTotalMs / 1000).toFixed(1)}s` : ''}`
    : recognition.value.faultIsolationDraftStatus === 'FAILED'
      ? `识别完成，但标准流程图未生成：${recognition.value.faultIsolationDraftIssues.join('；')}`
      : `识别完成，标准 Fault 流程已生成。${frontendTiming.value?.userPerceivedTotalMs ? ` 总耗时 ${(frontendTiming.value.userPerceivedTotalMs / 1000).toFixed(1)}s` : ''}`
  return feedback.value || '请选择 Word / 表格资料开始验证。'
})

function chooseFile() { input.value?.click() }
function stopTimer() { if (recognitionTimer) clearInterval(recognitionTimer); recognitionTimer = undefined }
const highlightedRegions = computed<VisionSourceRegion[]>(() => (visionRecognition.value?.visionSemantic.sourceRegions ?? []).filter((item) => highlightedRegionIds.value.includes(item.id)))
const focusRegion = computed(() => highlightedRegions.value[0] ?? null)
const recognizedFaultDraft = computed(() => sourceMode.value === 'image' ? visionRecognition.value?.faultIsolationDraft ?? null : recognition.value?.faultIsolationDraft ?? null)
const activeFaultDraft = computed(() => editorSession.workingDraft.value)
const editorValidation = computed(() => activeFaultDraft.value ? validateFaultEditorDraft(activeFaultDraft.value) : { validForXml: true, issues: [] })
function selectSourceMode(mode: SourceMode) { if (sourceMode.value !== mode) clearWorkspace(); sourceMode.value = mode }

watch(editorSession.businessRevision, (revision) => {
  if (revision > 0 && xmlGenerationStatus.value === 'GENERATED') xmlGenerationStatus.value = 'STALE'
})

async function onFileChange(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  if (!file) return
  error.value = ''; feedback.value = ''; parsedDocument.value = null; recognition.value = null; visionRecognition.value = null; editorSession.clearSession()
  highlightedRegionIds.value = []; if (imageUrl.value) URL.revokeObjectURL(imageUrl.value); imageUrl.value = null
  selectedGraphItem.value = null; highlightedCellIds.value = []; xmlGenerationStatus.value = 'NOT_GENERATED'; xmlResult.value = null; xmlDrawerOpen.value = false; frontendTiming.value = null
  const imageExtensions = /\.(png|jpe?g|webp)$/i
  if (sourceMode.value === 'word' && !file.name.toLowerCase().endsWith('.docx')) { selectedFile.value = null; error.value = '当前 Word 入口仅支持 .docx 格式。'; return }
  if (sourceMode.value === 'image' && (!imageExtensions.test(file.name) || file.size > 10 * 1024 * 1024)) { selectedFile.value = null; error.value = '流程图图片仅支持 PNG、JPG、JPEG、WEBP，且单文件不超过 10MB。'; return }
  selectedFile.value = file; uploading.value = true
  try {
    if (sourceMode.value === 'word') {
      parsedDocument.value = await parseWord(file)
      feedback.value = parsedDocument.value.tableCount > 0 ? '资料解析完成，已保留 Word 原始段落与表格结构。' : '资料解析完成，当前 Word 未识别到表格。'
    } else { imageUrl.value = URL.createObjectURL(file); feedback.value = '图片已就绪，可开始 AI 流程语义识别。' }
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '上传失败，请稍后重试。'
  } finally { uploading.value = false }
}

async function startRecognition() {
  error.value = ''
  if (sourceMode.value === 'word' && !parsedDocument.value) { error.value = '请先上传 Word / 表格资料。'; return }
  if (sourceMode.value === 'image' && !selectedFile.value) { error.value = '请先上传流程图图片。'; return }
  recognition.value = null; visionRecognition.value = null; editorSession.clearSession(); selectedGraphItem.value = null; highlightedCellIds.value = []; highlightedRegionIds.value = []; xmlGenerationStatus.value = 'NOT_GENERATED'; xmlResult.value = null; xmlDrawerOpen.value = false; frontendTiming.value = null
  recognizing.value = true; feedback.value = sourceMode.value === 'image' ? 'AI 正在理解流程图…' : 'AI 语义识别中…'; elapsedSeconds.value = 0
  const startedAt = Date.now(); const frontendStartedAt = performance.now(); frontendRecognitionStartedAt = frontendStartedAt
  stopTimer(); recognitionTimer = setInterval(() => { elapsedSeconds.value = Math.floor((Date.now() - startedAt) / 1000) }, 1000)
  try {
    const result = sourceMode.value === 'image' ? await recognizeImage(selectedFile.value!) : await recognizeSemantic(parsedDocument.value!)
    const apiResponseReceivedAt = performance.now()
    frontendTiming.value = { frontendApiWaitMs: apiResponseReceivedAt - frontendStartedAt, graphMappingMs: 0, graphLayoutMs: 0, frontendPostResponseMs: 0, userPerceivedTotalMs: 0 }
    if (sourceMode.value === 'image') visionRecognition.value = result as VisionRecognitionResponse
    else recognition.value = result as RecognitionResponse
    const recognizedDraft = sourceMode.value === 'image'
      ? (result as VisionRecognitionResponse).faultIsolationDraft
      : (result as RecognitionResponse).faultIsolationDraft
    if (recognizedDraft) editorSession.startSession(recognizedDraft)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : 'AI 识别失败，请稍后重试。'
  } finally { recognizing.value = false; stopTimer() }
}

function highlightEvidence(evidence: Evidence[]) {
  const visionIds = evidence.map((item) => item.cellId).filter((id) => id.startsWith('VISION::')).map((id) => id.slice('VISION::'.length))
  const cellIds = evidence.map((item) => item.cellId).filter((id) => !id.startsWith('VISION::'))
  highlightedCellIds.value = [...new Set(cellIds)]; highlightedRegionIds.value = [...new Set(visionIds)]
}
function highlightRegions(regionIds: string[]) { highlightedRegionIds.value = [...new Set(regionIds)] }
function recordCanvasRendered(metrics: { graphMappingMs: number; graphLayoutMs: number }) {
  if (!frontendTiming.value) return
  const renderedAt = performance.now()
  const startedAt = frontendRecognitionStartedAt ?? (renderedAt - frontendTiming.value.frontendApiWaitMs)
  frontendTiming.value = { ...frontendTiming.value, ...metrics, frontendPostResponseMs: renderedAt - startedAt - frontendTiming.value.frontendApiWaitMs, userPerceivedTotalMs: renderedAt - startedAt }
}
function clearHighlights() { highlightedCellIds.value = []; highlightedRegionIds.value = [] }
async function generateFinalXml() {
  const draft = activeFaultDraft.value
  if (!draft || xmlGenerating.value || !editorValidation.value.validForXml || aggregateReviewTasks(draft).length > 0) return
  error.value = ''; xmlGenerating.value = true
  try {
    const result = await compileFaultXml(draft)
    if (result.status === 'BLOCKED') { error.value = result.issues.join('；'); return }
    if (!result.xml) { error.value = '最终 XML 未生成，请稍后重试。'; return }
    xmlResult.value = result; xmlGenerationStatus.value = 'GENERATED'; xmlDrawerOpen.value = true
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '最终 XML 生成失败，请稍后重试。' }
  finally { xmlGenerating.value = false }
}
function clearWorkspace() {
  stopTimer(); selectedFile.value = null; parsedDocument.value = null; recognition.value = null; visionRecognition.value = null; editorSession.clearSession(); selectedGraphItem.value = null
  if (imageUrl.value) URL.revokeObjectURL(imageUrl.value); imageUrl.value = null; highlightedCellIds.value = []; highlightedRegionIds.value = []; feedback.value = ''; error.value = ''; elapsedSeconds.value = 0; xmlGenerationStatus.value = 'NOT_GENERATED'; xmlResult.value = null; xmlDrawerOpen.value = false; frontendTiming.value = null
  if (input.value) input.value.value = ''
}
function resetEditorDraft() {
  if (!confirmDiscardPendingPropertyEdit()) return
  if (!editorSession.dirty.value) return
  if (window.confirm('当前人工修改将被清除，是否恢复为 AI 识别结果？')) editorSession.resetToOriginal()
}
function confirmDiscardPendingPropertyEdit() {
  return !pendingPropertyEdit.value || window.confirm('当前属性修改尚未应用，是否放弃？')
}
function sameSelection(left: FaultGraphSelection | null, right: FaultGraphSelection | null) {
  if (!left || !right) return left === right
  return left.type === right.type && left.value.id === right.value.id
}
function onGraphSelection(next: FaultGraphSelection | null) {
  if (!sameSelection(selectedGraphItem.value, next) && !confirmDiscardPendingPropertyEdit()) { selectionRevision.value += 1; return }
  selectedGraphItem.value = next; activeReviewTask.value = null
}
function onReviewSelected(task: ReviewTask) { activeReviewTask.value = task }
function applyNodeEdit(command: FaultNodeEditCommand) {
  const labels = { action: '修改 Action', question: '修改 Question', end: '修改 End' } as const
  editorSession.applyDraftChange(labels[command.kind], (draft) => { applyFaultNodeEdit(draft, command, editorSession.identities.value) })
}
function addComponent(drop: FaultComponentDrop) {
  let createdNodeId: string | undefined; let structureError: string | undefined
  editorSession.applyStructureChange(`新增 ${drop.kind === 'action' ? 'Action' : drop.kind === 'question' ? 'Question' : 'End'}`, (snapshot) => {
    const result = addFaultComponent(snapshot.draft, snapshot.identities, snapshot.placements, drop); createdNodeId = result.nodeId; structureError = result.error
  })
  if (structureError) { window.alert(structureError); return }
  if (createdNodeId) { autoSelectNodeId.value = createdNodeId; autoSelectRevision.value += 1 }
}
function deleteSelectedNode(nodeId: string) {
  const draft = activeFaultDraft.value; if (!draft) return
  if (!confirmDiscardPendingPropertyEdit()) return
  const questionStep = nodeId.startsWith('Q::') ? draft.isolationSteps.find((step) => editorSession.identities.value.stepQuestionIds[step.id] === nodeId.slice(3)) : undefined
  if (questionStep?.answer && !window.confirm('删除 Question 将同时删除该 Question 的全部回答分支，是否继续？')) return
  let structureError: string | undefined
  editorSession.applyStructureChange('删除组件', (snapshot) => { structureError = deleteFaultComponent(snapshot.draft, snapshot.identities, snapshot.placements, nodeId).error })
  if (structureError) window.alert(structureError)
}
function setAnswerType(questionEditorId: string, type: EditorAnswerType) {
  const current = activeFaultDraft.value?.isolationSteps.find((step) => editorSession.identities.value.stepQuestionIds[step.id] === questionEditorId)?.answer
  const connected = current?.type === 'YES_NO' ? [current.yesAnswer, current.noAnswer].some((link) => Boolean(link?.targetRefId)) : current?.choices.some((link) => Boolean(link.targetRefId))
  if (current && current.type !== type && connected && !window.confirm('切换回答类型将清除当前回答分支及连接，是否继续？')) return
  let message: string | undefined; editorSession.applyStructureChange('设置回答类型', (snapshot) => { message = setQuestionAnswerType(snapshot.draft, snapshot.identities, questionEditorId, type).error })
  if (message) window.alert(message)
}
function addQuestionChoice(questionEditorId: string) { editorSession.applyStructureChange('添加 Choice', (snapshot) => { const result = addChoice(snapshot.draft, snapshot.identities, questionEditorId); if (result.error) window.alert(result.error) }) }
function updateBranchChoice(branchId: string, text: string) { editorSession.applyStructureChange('修改 Choice', (snapshot) => { const result = updateChoiceText(snapshot.draft, snapshot.identities, branchId, text); if (result.error) window.alert(result.error) }) }
function removeBranchChoice(branchId: string) { editorSession.applyStructureChange('删除 Choice', (snapshot) => { const result = removeChoice(snapshot.draft, snapshot.identities, branchId); if (result.error) window.alert(result.error) }) }
function connectQuestionBranch(payload: { branchId: string; target: BranchTarget }) {
  let message: string | undefined; editorSession.applyStructureChange('连接分支', (snapshot) => { message = connectBranch(snapshot.draft, snapshot.identities, payload.branchId, payload.target).error })
  if (message) { window.alert(message); return }
  autoSelectNodeId.value = `EDGE::BRANCH::${payload.branchId}`; autoSelectRevision.value += 1
}
function disconnectQuestionBranch(branchId: string) {
  const draft = activeFaultDraft.value; if (!draft) return
  const resolved = resolveBranch(draft, editorSession.identities.value, branchId)
  if (!resolved) { window.alert('当前分支已不存在。'); return }
  let message: string | undefined
  const changed = editorSession.applyStructureChange('删除连线', (snapshot) => { message = disconnectBranch(snapshot.draft, snapshot.identities, branchId).error })
  if (message) { window.alert(message); return }
  if (changed) { autoSelectNodeId.value = `Q::${resolved.questionEditorId}`; autoSelectRevision.value += 1 }
}
function reconnectQuestionBranch(branchId: string) {
  const draft = activeFaultDraft.value; if (!draft) return
  const resolved = resolveBranch(draft, editorSession.identities.value, branchId)
  if (!resolved) { window.alert('当前分支已不存在。'); return }
  autoSelectNodeId.value = `Q::${resolved.questionEditorId}`; autoSelectRevision.value += 1
}
function deleteGraphSelection(selection: FaultGraphSelection) {
  if (selection.type === 'edge') {
    if (selection.value.kind === 'branch' && selection.value.branchId) disconnectQuestionBranch(selection.value.branchId)
    return
  }
  if (selection.value.kind === 'action' || selection.value.kind === 'question' || selection.value.kind === 'end') deleteSelectedNode(selection.value.id)
}
function completeReviewTask(task: ReviewTask) {
  const draft = activeFaultDraft.value; if (!draft) return
  const before = aggregateReviewTasks(draft); const index = before.findIndex((item) => item.id === task.id)
  const changed = editorSession.applyDraftChange('完成复核', (next) => resolveReviewTask(task, next))
  if (!changed) return
  const remaining = activeFaultDraft.value ? aggregateReviewTasks(activeFaultDraft.value) : []
  const next = remaining[Math.min(Math.max(index, 0), Math.max(remaining.length - 1, 0))] ?? null
  activeReviewTask.value = next; reviewFocusTask.value = next; reviewFocusRevision.value += 1
  if (!next) { selectedGraphItem.value = null; selectionRevision.value += 1 }
}
function requestExitEdit() { if (confirmDiscardPendingPropertyEdit()) editorSession.exitEdit() }
function requestUndo() { if (confirmDiscardPendingPropertyEdit()) editorSession.undo() }
function requestRedo() { if (confirmDiscardPendingPropertyEdit()) editorSession.redo() }
onUnmounted(() => { stopTimer(); if (imageUrl.value) URL.revokeObjectURL(imageUrl.value) })
</script>

<template>
  <main class="workbench" :class="{ 'details-expanded': technicalDetailsExpanded }">
    <header class="workbench-header">
      <div><h1>Fault AI 技术验证</h1><p class="subtitle">随机资料 → 标准 Fault 流程验证</p></div>
      <span class="stage">技术 Demo</span>
    </header>

    <section class="toolbar" aria-label="文件操作">
      <input ref="input" class="visually-hidden" type="file" :accept="sourceMode === 'word' ? '.docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document' : '.png,.jpg,.jpeg,.webp,image/png,image/jpeg,image/webp'" @change="onFileChange" />
      <div class="source-mode" aria-label="输入类型"><span>输入类型</span><button class="source-mode-button" :class="{ active: sourceMode === 'word' }" type="button" @click="selectSourceMode('word')">Word / 表格</button><button class="source-mode-button" :class="{ active: sourceMode === 'image' }" type="button" @click="selectSourceMode('image')">流程图图片</button></div>
      <div class="file-status" aria-live="polite"><span v-if="selectedFile" class="file-name">{{ parsedDocument?.fileName ?? selectedFile.name }}</span><span v-else>尚未选择资料</span><span v-if="fileSize" class="file-size">{{ fileSize }}</span><span v-if="parsedDocument || imageUrl" class="success-badge">已就绪</span></div>
      <div class="toolbar-actions"><button class="button secondary" type="button" :disabled="uploading" @click="chooseFile">{{ uploading ? '上传中…' : sourceMode === 'image' ? '上传图片' : '上传资料' }}</button><button class="button primary" type="button" :disabled="recognizing || (sourceMode === 'word' ? !parsedDocument : !selectedFile)" @click="startRecognition">{{ recognizing ? '识别中…' : '开始识别' }}</button><button class="button ghost" type="button" @click="clearWorkspace">清空</button></div>
    </section>

    <RecognitionStatusBar class="status-bar" :state="recognitionState" :message="statusMessage" :elapsed-seconds="elapsedSeconds" />

    <section class="workspace-grid" aria-label="Fault 识别与编辑工作台">
      <SourcePanel :document="parsedDocument" :highlighted-cell-ids="highlightedCellIds" :image-url="imageUrl" :highlighted-regions="highlightedRegions" :focus-region="focusRegion" @clear-highlights="clearHighlights" />
      <section class="workspace-panel flow-canvas-panel" aria-label="标准 Fault 流程图主画布">
        <header class="panel-heading"><div><h2>标准 Fault 流程图</h2></div><span v-if="activeFaultDraft" class="flow-status" :class="activeFaultDraft.status.toLowerCase()">{{ activeFaultDraft.status }}</span></header>
        <StandardFaultGraphView v-if="activeFaultDraft" :draft="activeFaultDraft" :identities="editorSession.identities.value" :placements="editorSession.placements.value" :editor-validation="editorValidation" :selection="selectedGraphItem" :selection-revision="selectionRevision" :auto-select-node-id="autoSelectNodeId" :auto-select-revision="autoSelectRevision" :review-focus-task="reviewFocusTask" :review-focus-revision="reviewFocusRevision" :session-key="editorSession.sessionKey.value" :editing="editorSession.isEditing.value" :dirty="editorSession.dirty.value" :can-undo="editorSession.canUndo.value" :can-redo="editorSession.canRedo.value" :xml-status="xmlGenerationStatus" :xml-generating="xmlGenerating" @highlight="highlightEvidence" @selection-change="onGraphSelection" @review-selected="onReviewSelected" @component-drop="addComponent" @branch-connect="connectQuestionBranch" @delete-selection="deleteGraphSelection" @canvas-rendered="recordCanvasRendered" @enter-edit="editorSession.enterEdit" @exit-edit="requestExitEdit" @undo="requestUndo" @redo="requestRedo" @reset-draft="resetEditorDraft" @generate-xml="generateFinalXml" @view-xml="xmlDrawerOpen = true" />
        <div v-else-if="recognizing" class="canvas-loading"><span class="status-spinner" aria-hidden="true" /><strong>{{ sourceMode === 'image' ? '正在理解流程图并构建标准流程' : '正在识别并构建故障关系' }}</strong><p>当前后端为同步识别请求，完成后将在此展示标准 Fault 流程。</p><div class="canvas-skeleton" aria-hidden="true"><i /><i /><i /></div></div>
        <div v-else-if="visionRecognition" class="empty-state canvas-empty"><span class="empty-mark" aria-hidden="true">!</span><p>图片 Vision 语义未能生成标准 Fault 流程图。</p></div>
        <div v-else-if="recognition?.faultIsolationDraftStatus === 'FAILED'" class="canvas-error"><span class="empty-mark" aria-hidden="true">!</span><strong>标准 Fault 流程图无法生成</strong><p>{{ recognition.faultIsolationDraftIssues.join('；') }}</p></div>
        <div v-else class="empty-state canvas-empty"><span class="empty-mark" aria-hidden="true">◇</span><p>上传资料并开始识别后，标准 Fault 流程将在此生成。</p></div>
      </section>
      <FaultInspectorPanel :draft="activeFaultDraft" :original-draft="editorSession.originalDraft.value" :identities="editorSession.identities.value" :selection="selectedGraphItem" :review-task="activeReviewTask" :editing="editorSession.isEditing.value" @highlight="highlightEvidence" @apply-node-edit="applyNodeEdit" @delete-node="deleteSelectedNode" @set-answer-type="setAnswerType" @add-choice="addQuestionChoice" @update-choice="updateBranchChoice" @remove-choice="removeBranchChoice" @disconnect-branch="disconnectQuestionBranch" @reconnect-branch="reconnectQuestionBranch" @resolve-review="completeReviewTask" @pending-change="pendingPropertyEdit = $event" />
    </section>
    <TechnicalDetailsPanel :recognition="recognition" :vision-recognition="visionRecognition" :frontend-timing="frontendTiming" @highlight="highlightEvidence" @highlight-regions="highlightRegions" @expanded-change="technicalDetailsExpanded = $event" />
    <FinalFaultXmlDrawer :open="xmlDrawerOpen" :result="xmlResult" :source-file-name="parsedDocument?.fileName ?? selectedFile?.name ?? null" @close="xmlDrawerOpen = false" />
  </main>
</template>
