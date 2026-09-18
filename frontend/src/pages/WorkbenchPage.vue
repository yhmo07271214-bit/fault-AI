<script setup lang="ts">
import { computed, ref } from 'vue'
import EmptyPanel from '../components/EmptyPanel.vue'
import ParsedDocumentContent from '../components/ParsedDocumentContent.vue'
import SemanticDraftView from '../components/SemanticDraftView.vue'
import SemanticGraph from '../components/SemanticGraph.vue'
import CanonicalFlowView from '../components/CanonicalFlowView.vue'
import FaultIsolationDraftView from '../components/FaultIsolationDraftView.vue'
import StandardFaultGraphView from '../components/StandardFaultGraphView.vue'
import { parseWord } from '../api/documents'
import { recognizeSemantic } from '../api/ai'
import type { Evidence, ParsedDocument, RecognitionResponse } from '../types/fault'

type Tab = 'semantic' | 'standard' | 'draft' | 'flow' | 'xml'

const input = ref<HTMLInputElement>()
const selectedFile = ref<File | null>(null)
const parsedDocument = ref<ParsedDocument | null>(null)
const activeTab = ref<Tab>('semantic')
const uploading = ref(false)
const recognizing = ref(false)
const recognition = ref<RecognitionResponse | null>(null)
const highlightedCellIds = ref<string[]>([])
const feedback = ref('')
const error = ref('')

const fileSize = computed(() => {
  const bytes = selectedFile.value?.size
  if (bytes === undefined) return ''
  return `${(bytes / 1024).toFixed(1)} KB`
})

function chooseFile() {
  input.value?.click()
}

async function onFileChange(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  if (!file) return

  error.value = ''
  feedback.value = ''
  parsedDocument.value = null
  recognition.value = null
  highlightedCellIds.value = []
  if (!file.name.toLowerCase().endsWith('.docx')) {
    selectedFile.value = null
    error.value = '仅支持 .docx 格式的 Word 文件。'
    return
  }

  selectedFile.value = file
  uploading.value = true
  try {
    parsedDocument.value = await parseWord(file)
    feedback.value = parsedDocument.value.tableCount > 0
      ? '上传并解析成功：已保留 Word 原始段落与表格结构。'
      : '上传并解析成功：当前 Word 未识别到表格。'
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '上传失败，请稍后重试。'
  } finally {
    uploading.value = false
  }
}

async function startRecognition() {
  error.value = ''
  if (!parsedDocument.value) {
    error.value = '请先上传 Word。'
    return
  }
  recognizing.value = true
  feedback.value = 'AI 语义识别中…'
  try {
    recognition.value = await recognizeSemantic(parsedDocument.value)
    highlightedCellIds.value = []
    activeTab.value = 'semantic'
    feedback.value = recognition.value.faultIsolationDraftStatus === 'READY'
      ? 'AI 语义识别完成，Fault XSD Draft 已生成。'
      : recognition.value.faultIsolationDraftStatus === 'REVIEW_REQUIRED'
        ? 'AI 语义识别完成，Fault XSD Draft 已生成，但存在需要人工复核的内容。'
        : `AI 语义识别完成，Fault XSD Draft 生成失败：${recognition.value.faultIsolationDraftIssues.join('；')}`
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : 'AI 识别失败，请稍后重试。'
  } finally {
    recognizing.value = false
  }
}

function highlightEvidence(evidence: Evidence[]) {
  highlightedCellIds.value = [...new Set(evidence.map((item) => item.cellId))]
}

function clearHighlights() {
  highlightedCellIds.value = []
}

function clearWorkspace() {
  selectedFile.value = null
  parsedDocument.value = null
  recognition.value = null
  highlightedCellIds.value = []
  feedback.value = ''
  error.value = ''
  if (input.value) input.value.value = ''
}

const tabs: Array<{ id: Tab; label: string }> = [
  { id: 'semantic', label: 'AI 语义结果' },
  { id: 'standard', label: '标准故障流程图' },
  { id: 'draft', label: 'Fault XSD Draft' },
  { id: 'flow', label: 'Canonical Fault Flow' },
  { id: 'xml', label: 'Fault XML' },
]
</script>

<template>
  <main class="workbench">
    <header class="hero">
      <div>
        <p class="eyebrow">TECHNICAL DEMO · BATCH 3</p>
        <h1>Fault AI 技术验证</h1>
        <p class="subtitle">面向随机 Word 故障表格的 AI 语义理解验证工作台</p>
      </div>
      <span class="stage">Canonical 中间模型</span>
    </header>

    <section class="toolbar" aria-label="文件操作">
      <input ref="input" class="visually-hidden" type="file" accept=".docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document" @change="onFileChange" />
      <button class="button primary" type="button" :disabled="uploading" @click="chooseFile">{{ uploading ? '上传中…' : '上传 Word' }}</button>
      <div class="file-status" aria-live="polite">
        <span v-if="selectedFile" class="file-name">{{ parsedDocument?.fileName ?? selectedFile.name }}</span>
        <span v-else>尚未选择 Word 文件</span>
        <span v-if="fileSize" class="file-size">{{ fileSize }}</span>
        <span v-if="parsedDocument" class="success-badge">已解析</span>
      </div>
      <div class="toolbar-actions">
        <button class="button secondary" type="button" :disabled="recognizing || !parsedDocument" @click="startRecognition">{{ recognizing ? '识别中…' : '开始识别' }}</button>
        <button class="button ghost" type="button" @click="clearWorkspace">清空</button>
      </div>
    </section>

    <p v-if="feedback" class="notice success" role="status">{{ feedback }}</p>
    <p v-if="recognition?.requestId" class="debug-meta">Request ID: {{ recognition.requestId }}<template v-if="recognition.debugLogFileName"> · Debug Log: {{ recognition.debugLogFileName }}</template></p>
    <p v-if="error" class="notice error" role="alert">{{ error }}</p>

    <section class="main-grid">
      <section class="panel source-panel" aria-label="原始 Word / 表格区域">
        <h2>原始 Word / 表格区域</h2>
        <ParsedDocumentContent v-if="parsedDocument" :document="parsedDocument" :highlighted-cell-ids="highlightedCellIds" />
        <button v-if="highlightedCellIds.length" class="clear-highlight" type="button" @click="clearHighlights">清除 AI 高亮</button>
        <div v-else class="empty-state"><span class="empty-mark" aria-hidden="true">◇</span><p>上传 Word 后在此展示解析出的原始表格</p></div>
      </section>
      <section class="panel graph-panel" aria-label="AI 故障关系图区域">
        <h2>AI 故障关系图区域</h2>
        <SemanticGraph v-if="recognition" :draft="recognition.draft" @highlight="highlightEvidence" />
        <div v-else class="empty-state"><span class="empty-mark" aria-hidden="true">◇</span><p>AI 识别后在此展示 Fault 拓扑关系</p></div>
      </section>
    </section>

    <section class="results" aria-label="结果区域">
      <div class="tabs" role="tablist" aria-label="预留结果">
        <button v-for="tab in tabs" :key="tab.id" class="tab" :class="{ active: activeTab === tab.id }" type="button" role="tab" :aria-selected="activeTab === tab.id" @click="activeTab = tab.id">{{ tab.label }}</button>
      </div>
      <div v-if="activeTab === 'semantic' && recognition" class="semantic-tab-panel" role="tabpanel">
        <SemanticDraftView :draft="recognition.draft" :raw-model-response="recognition.rawModelResponse" :semantic-topology-fingerprint="recognition.semanticTopologyFingerprint" @highlight="highlightEvidence" />
      </div>
      <div v-else-if="activeTab === 'standard' && recognition?.faultIsolationDraft" class="semantic-tab-panel" role="tabpanel">
        <StandardFaultGraphView :draft="recognition.faultIsolationDraft" @highlight="highlightEvidence" />
      </div>
      <div v-else-if="activeTab === 'standard' && recognition?.faultIsolationDraftStatus === 'FAILED'" class="tab-panel" role="tabpanel">
        <span class="empty-mark" aria-hidden="true">!</span><p>标准 Fault 流程图无法生成：{{ recognition.faultIsolationDraftIssues.join('；') }}</p>
      </div>
      <div v-else-if="activeTab === 'draft' && recognition?.faultIsolationDraft" class="semantic-tab-panel" role="tabpanel">
        <FaultIsolationDraftView :draft="recognition.faultIsolationDraft" @highlight="highlightEvidence" />
      </div>
      <div v-else-if="activeTab === 'draft' && recognition?.faultIsolationDraftStatus === 'FAILED'" class="tab-panel" role="tabpanel">
        <span class="empty-mark" aria-hidden="true">!</span><p>Fault XSD Draft 生成失败：{{ recognition.faultIsolationDraftIssues.join('；') }}</p>
      </div>
      <div v-else-if="activeTab === 'flow' && recognition?.canonicalFlow" class="semantic-tab-panel" role="tabpanel">
        <CanonicalFlowView :flow="recognition.canonicalFlow" @highlight="highlightEvidence" />
      </div>
      <div v-else-if="activeTab === 'flow' && recognition?.canonicalStatus === 'FAILED'" class="tab-panel" role="tabpanel">
        <span class="empty-mark" aria-hidden="true">!</span><p>Canonical Fault Flow 生成失败：{{ recognition.canonicalIssues.join('；') }}</p>
      </div>
      <div v-else class="tab-panel" role="tabpanel">
        <span class="empty-mark" aria-hidden="true">◇</span>
        <p>{{ activeTab === 'flow' || activeTab === 'draft' || activeTab === 'standard' ? '请先上传 Word 并开始识别。' : `${tabs.find((tab) => tab.id === activeTab)?.label }将在后续 Batch 填充。` }}</p>
      </div>
    </section>
  </main>
</template>
