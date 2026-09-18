<script setup lang="ts">
import { ref } from 'vue'
import SemanticGraph from '../SemanticGraph.vue'
import SemanticDraftView from '../SemanticDraftView.vue'
import FaultIsolationDraftView from '../FaultIsolationDraftView.vue'
import CanonicalFlowView from '../CanonicalFlowView.vue'
import PerformanceAnalysisView from './PerformanceAnalysisView.vue'
import type { Evidence, RecognitionFrontendTiming, RecognitionResponse } from '../../types/fault'

type Tab = 'graph' | 'semantic' | 'draft' | 'canonical' | 'performance' | 'debug'
const props = defineProps<{ recognition: RecognitionResponse | null; frontendTiming: RecognitionFrontendTiming | null }>()
const emit = defineEmits<{ highlight: [evidence: Evidence[]]; expandedChange: [expanded: boolean] }>()
const expanded = ref(false)
const activeTab = ref<Tab>('graph')
const tabs: Array<{ id: Tab; label: string }> = [
  { id: 'graph', label: 'AI 语义关系图' }, { id: 'semantic', label: '语义 JSON' }, { id: 'draft', label: 'Fault XSD 草稿' },
  { id: 'canonical', label: '标准流程' }, { id: 'performance', label: '性能分析' }, { id: 'debug', label: '调试信息' },
]
</script>

<template>
  <section class="technical-details" :class="{ expanded }" aria-label="技术详情">
    <button class="technical-summary" type="button" :aria-expanded="expanded" @click="expanded = !expanded; emit('expandedChange', expanded)"><span><span class="technical-chevron" :class="{ expanded }">›</span><strong>技术详情</strong><small>AI 语义、草稿、标准流程与调试信息</small></span><span>{{ expanded ? '收起' : '展开' }}</span></button>
    <div v-if="expanded" class="technical-content">
      <div class="tabs" role="tablist" aria-label="技术详情 Tab"><button v-for="tab in tabs" :key="tab.id" class="tab" :class="{ active: activeTab === tab.id }" type="button" role="tab" :aria-selected="activeTab === tab.id" @click="activeTab = tab.id">{{ tab.label }}</button></div>
      <div v-if="recognition" class="semantic-tab-panel" role="tabpanel">
        <SemanticGraph v-if="activeTab === 'graph'" :draft="recognition.draft" @highlight="emit('highlight', $event)" />
        <SemanticDraftView v-else-if="activeTab === 'semantic'" :draft="recognition.draft" :raw-model-response="recognition.rawModelResponse" :semantic-topology-fingerprint="recognition.semanticTopologyFingerprint" @highlight="emit('highlight', $event)" />
        <FaultIsolationDraftView v-else-if="activeTab === 'draft' && recognition.faultIsolationDraft" :draft="recognition.faultIsolationDraft" @highlight="emit('highlight', $event)" />
        <CanonicalFlowView v-else-if="activeTab === 'canonical' && recognition.canonicalFlow" :flow="recognition.canonicalFlow" @highlight="emit('highlight', $event)" />
        <PerformanceAnalysisView v-else-if="activeTab === 'performance'" :backend="recognition.timing" :frontend="frontendTiming" />
        <div v-else-if="activeTab === 'debug'" class="debug-panel"><p>Request ID: {{ recognition.requestId }}</p><p>Debug Log: {{ recognition.debugLogFileName ?? '无' }}</p><p>Fault Draft: {{ recognition.faultIsolationDraftStatus }}</p><p>Canonical: {{ recognition.canonicalStatus }}</p></div>
        <div v-else class="tab-panel"><span class="empty-mark" aria-hidden="true">◇</span><p>当前识别结果未生成此项。</p></div>
      </div>
      <div v-else class="tab-panel"><span class="empty-mark" aria-hidden="true">◇</span><p>上传资料并开始识别后，可查看技术详情。</p></div>
    </div>
  </section>
</template>
