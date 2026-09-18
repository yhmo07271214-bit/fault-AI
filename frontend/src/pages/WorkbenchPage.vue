<script setup lang="ts">
import { computed, onUnmounted, ref } from 'vue'
import SourcePanel from '../components/workbench/SourcePanel.vue'
import RecognitionStatusBar from '../components/workbench/RecognitionStatusBar.vue'
import FaultInspectorPanel from '../components/workbench/FaultInspectorPanel.vue'
import TechnicalDetailsPanel from '../components/workbench/TechnicalDetailsPanel.vue'
import FinalFaultXmlDrawer from '../components/workbench/FinalFaultXmlDrawer.vue'
import StandardFaultGraphView from '../components/StandardFaultGraphView.vue'
import { parseWord } from '../api/documents'
import { recognizeSemantic } from '../api/ai'
import { compileFaultXml } from '../api/faultXml'
import type { Evidence, FaultXmlCompileResponse, FaultXmlGenerationStatus, ParsedDocument, RecognitionFrontendTiming, RecognitionResponse } from '../types/fault'
import type { FaultGraphSelection } from '../components/workbench/faultSelection'

type SourceMode = 'word' | 'image'
type RecognitionState = 'IDLE' | 'PARSING' | 'READY_TO_RECOGNIZE' | 'RECOGNIZING' | 'COMPLETED' | 'FAILED'

const input = ref<HTMLInputElement>()
const sourceMode = ref<SourceMode>('word')
const selectedFile = ref<File | null>(null)
const parsedDocument = ref<ParsedDocument | null>(null)
const uploading = ref(false)
const recognizing = ref(false)
const recognition = ref<RecognitionResponse | null>(null)
const selectedGraphItem = ref<FaultGraphSelection | null>(null)
const technicalDetailsExpanded = ref(false)
const xmlGenerationStatus = ref<FaultXmlGenerationStatus>('NOT_GENERATED')
const xmlResult = ref<FaultXmlCompileResponse | null>(null)
const xmlDrawerOpen = ref(false)
const xmlGenerating = ref(false)
const frontendTiming = ref<RecognitionFrontendTiming | null>(null)
const highlightedCellIds = ref<string[]>([])
const feedback = ref('')
const error = ref('')
const elapsedSeconds = ref(0)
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
  if (recognition.value) return 'COMPLETED'
  if (parsedDocument.value) return 'READY_TO_RECOGNIZE'
  return 'IDLE'
})
const statusMessage = computed(() => {
  if (error.value) return error.value
  if (recognizing.value) return 'AI 语义识别中…'
  if (uploading.value) return '正在解析原始资料…'
  if (recognition.value) return recognition.value.faultIsolationDraftStatus === 'REVIEW_REQUIRED'
    ? `识别完成，存在需要人工复核的内容。${frontendTiming.value?.userPerceivedTotalMs ? ` 总耗时 ${(frontendTiming.value.userPerceivedTotalMs / 1000).toFixed(1)}s` : ''}`
    : recognition.value.faultIsolationDraftStatus === 'FAILED'
      ? `识别完成，但标准流程图未生成：${recognition.value.faultIsolationDraftIssues.join('；')}`
      : `识别完成，标准 Fault 流程已生成。${frontendTiming.value?.userPerceivedTotalMs ? ` 总耗时 ${(frontendTiming.value.userPerceivedTotalMs / 1000).toFixed(1)}s` : ''}`
  return feedback.value || '请选择 Word / 表格资料开始验证。'
})

function chooseFile() { input.value?.click() }
function stopTimer() { if (recognitionTimer) clearInterval(recognitionTimer); recognitionTimer = undefined }
function selectSourceMode(mode: SourceMode) { if (mode === 'word') sourceMode.value = mode }

async function onFileChange(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  if (!file) return
  error.value = ''; feedback.value = ''; parsedDocument.value = null; recognition.value = null
  selectedGraphItem.value = null; highlightedCellIds.value = []; xmlGenerationStatus.value = 'NOT_GENERATED'; xmlResult.value = null; xmlDrawerOpen.value = false; frontendTiming.value = null
  if (!file.name.toLowerCase().endsWith('.docx')) {
    selectedFile.value = null; error.value = '当前仅支持 .docx 格式的 Word 文件。'; return
  }
  selectedFile.value = file; uploading.value = true
  try {
    parsedDocument.value = await parseWord(file)
    feedback.value = parsedDocument.value.tableCount > 0 ? '资料解析完成，已保留 Word 原始段落与表格结构。' : '资料解析完成，当前 Word 未识别到表格。'
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '上传失败，请稍后重试。'
  } finally { uploading.value = false }
}

async function startRecognition() {
  error.value = ''
  if (!parsedDocument.value) { error.value = '请先上传 Word / 表格资料。'; return }
  recognition.value = null; selectedGraphItem.value = null; highlightedCellIds.value = []; xmlGenerationStatus.value = 'NOT_GENERATED'; xmlResult.value = null; xmlDrawerOpen.value = false; frontendTiming.value = null
  recognizing.value = true; feedback.value = 'AI 语义识别中…'; elapsedSeconds.value = 0
  const startedAt = Date.now(); const frontendStartedAt = performance.now(); frontendRecognitionStartedAt = frontendStartedAt
  stopTimer(); recognitionTimer = setInterval(() => { elapsedSeconds.value = Math.floor((Date.now() - startedAt) / 1000) }, 1000)
  try {
    const result = await recognizeSemantic(parsedDocument.value)
    const apiResponseReceivedAt = performance.now()
    frontendTiming.value = { frontendApiWaitMs: apiResponseReceivedAt - frontendStartedAt, graphMappingMs: 0, graphLayoutMs: 0, frontendPostResponseMs: 0, userPerceivedTotalMs: 0 }
    recognition.value = result
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : 'AI 识别失败，请稍后重试。'
  } finally { recognizing.value = false; stopTimer() }
}

function highlightEvidence(evidence: Evidence[]) { highlightedCellIds.value = [...new Set(evidence.map((item) => item.cellId))] }
function recordCanvasRendered(metrics: { graphMappingMs: number; graphLayoutMs: number }) {
  if (!frontendTiming.value) return
  const renderedAt = performance.now()
  const startedAt = frontendRecognitionStartedAt ?? (renderedAt - frontendTiming.value.frontendApiWaitMs)
  frontendTiming.value = { ...frontendTiming.value, ...metrics, frontendPostResponseMs: renderedAt - startedAt - frontendTiming.value.frontendApiWaitMs, userPerceivedTotalMs: renderedAt - startedAt }
}
function clearHighlights() { highlightedCellIds.value = [] }
async function generateFinalXml() {
  const draft = recognition.value?.faultIsolationDraft
  if (!draft || xmlGenerating.value) return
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
  stopTimer(); selectedFile.value = null; parsedDocument.value = null; recognition.value = null; selectedGraphItem.value = null
  highlightedCellIds.value = []; feedback.value = ''; error.value = ''; elapsedSeconds.value = 0; xmlGenerationStatus.value = 'NOT_GENERATED'; xmlResult.value = null; xmlDrawerOpen.value = false; frontendTiming.value = null
  if (input.value) input.value.value = ''
}
onUnmounted(stopTimer)
</script>

<template>
  <main class="workbench" :class="{ 'details-expanded': technicalDetailsExpanded }">
    <header class="workbench-header">
      <div><h1>Fault AI 技术验证</h1><p class="subtitle">随机资料 → 标准 Fault 流程验证</p></div>
      <span class="stage">技术 Demo</span>
    </header>

    <section class="toolbar" aria-label="文件操作">
      <input ref="input" class="visually-hidden" type="file" accept=".docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document" @change="onFileChange" />
      <div class="source-mode" aria-label="输入类型"><span>输入类型</span><button class="source-mode-button" :class="{ active: sourceMode === 'word' }" type="button" @click="selectSourceMode('word')">Word / 表格</button><button class="source-mode-button disabled" type="button" title="将在后续 Vision Demo 接入" aria-disabled="true">流程图图片 · 后续</button></div>
      <div class="file-status" aria-live="polite"><span v-if="selectedFile" class="file-name">{{ parsedDocument?.fileName ?? selectedFile.name }}</span><span v-else>尚未选择资料</span><span v-if="fileSize" class="file-size">{{ fileSize }}</span><span v-if="parsedDocument" class="success-badge">已解析</span></div>
      <div class="toolbar-actions"><button class="button secondary" type="button" :disabled="uploading" @click="chooseFile">{{ uploading ? '上传中…' : '上传资料' }}</button><button class="button primary" type="button" :disabled="recognizing || !parsedDocument" @click="startRecognition">{{ recognizing ? '识别中…' : '开始识别' }}</button><button class="button ghost" type="button" @click="clearWorkspace">清空</button></div>
    </section>

    <RecognitionStatusBar class="status-bar" :state="recognitionState" :message="statusMessage" :elapsed-seconds="elapsedSeconds" />

    <section class="workspace-grid" aria-label="Fault 识别与编辑工作台">
      <SourcePanel :document="parsedDocument" :highlighted-cell-ids="highlightedCellIds" @clear-highlights="clearHighlights" />
      <section class="workspace-panel flow-canvas-panel" aria-label="标准 Fault 流程图主画布">
        <header class="panel-heading"><div><h2>标准 Fault 流程图</h2></div><span v-if="recognition?.faultIsolationDraft" class="flow-status" :class="recognition.faultIsolationDraft.status.toLowerCase()">{{ recognition.faultIsolationDraft.status }}</span></header>
        <StandardFaultGraphView v-if="recognition?.faultIsolationDraft" :draft="recognition.faultIsolationDraft" :xml-status="xmlGenerationStatus" :xml-generating="xmlGenerating" @highlight="highlightEvidence" @selection-change="selectedGraphItem = $event" @canvas-rendered="recordCanvasRendered" @generate-xml="generateFinalXml" @view-xml="xmlDrawerOpen = true" />
        <div v-else-if="recognizing" class="canvas-loading"><span class="status-spinner" aria-hidden="true" /><strong>正在识别并构建故障关系</strong><p>当前后端为同步识别请求，完成后将在此展示标准 Fault 流程。</p><div class="canvas-skeleton" aria-hidden="true"><i /><i /><i /></div></div>
        <div v-else-if="recognition?.faultIsolationDraftStatus === 'FAILED'" class="canvas-error"><span class="empty-mark" aria-hidden="true">!</span><strong>标准 Fault 流程图无法生成</strong><p>{{ recognition.faultIsolationDraftIssues.join('；') }}</p></div>
        <div v-else class="empty-state canvas-empty"><span class="empty-mark" aria-hidden="true">◇</span><p>上传资料并开始识别后，标准 Fault 流程将在此生成。</p></div>
      </section>
      <FaultInspectorPanel :draft="recognition?.faultIsolationDraft ?? null" :selection="selectedGraphItem" @highlight="highlightEvidence" />
    </section>
    <TechnicalDetailsPanel :recognition="recognition" :frontend-timing="frontendTiming" @highlight="highlightEvidence" @expanded-change="technicalDetailsExpanded = $event" />
    <FinalFaultXmlDrawer :open="xmlDrawerOpen" :result="xmlResult" :source-file-name="parsedDocument?.fileName ?? selectedFile?.name ?? null" @close="xmlDrawerOpen = false" />
  </main>
</template>
