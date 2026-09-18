<script setup lang="ts">
import type { RecognitionFrontendTiming, RecognitionTiming } from '../../types/fault'

defineProps<{ backend: RecognitionTiming | null; frontend: RecognitionFrontendTiming | null }>()

function duration(ms: number) { return ms >= 1000 ? `${(ms / 1000).toFixed(2)}s` : `${Math.round(ms)}ms` }
function ratio(ms: number, total: number) { return total > 0 ? `${(ms / total * 100).toFixed(1)}%` : '—' }
</script>

<template>
  <section v-if="backend" class="performance-analysis">
    <div class="performance-heading"><div><span>本次识别总耗时</span><strong>{{ duration(frontend?.userPerceivedTotalMs ?? backend.totalBackendMs) }}</strong></div><p>AI Provider 等待耗时：{{ duration(backend.aiProviderTotalMs) }}（{{ ratio(backend.aiProviderTotalMs, backend.totalBackendMs) }}）</p></div>
    <table><thead><tr><th>阶段</th><th>耗时</th><th>后端占比</th></tr></thead><tbody>
      <tr><td>AI Provider 调用</td><td>{{ duration(backend.aiProviderTotalMs) }}</td><td>{{ ratio(backend.aiProviderTotalMs, backend.totalBackendMs) }}</td></tr>
      <tr><td>AI 响应解析</td><td>{{ duration(backend.aiResponseParseMs) }}</td><td>{{ ratio(backend.aiResponseParseMs, backend.totalBackendMs) }}</td></tr>
      <tr><td>Semantic Stable ID</td><td>{{ duration(backend.semanticStableIdMs) }}</td><td>{{ ratio(backend.semanticStableIdMs, backend.totalBackendMs) }}</td></tr>
      <tr><td>Semantic 校验</td><td>{{ duration(backend.semanticValidationMs) }}</td><td>{{ ratio(backend.semanticValidationMs, backend.totalBackendMs) }}</td></tr>
      <tr><td>Fault Draft 构建</td><td>{{ duration(backend.faultDraftBuildMs) }}</td><td>{{ ratio(backend.faultDraftBuildMs, backend.totalBackendMs) }}</td></tr>
      <tr><td>Canonical 构建</td><td>{{ duration(backend.canonicalBuildMs) }}</td><td>{{ ratio(backend.canonicalBuildMs, backend.totalBackendMs) }}</td></tr>
      <tr class="total"><td>后端 AI 返回后处理总计</td><td>{{ duration(backend.localProcessingAfterAiMs) }}</td><td>{{ ratio(backend.localProcessingAfterAiMs, backend.totalBackendMs) }}</td></tr>
      <tr v-if="frontend"><td>前端 Graph Mapping</td><td>{{ duration(frontend.graphMappingMs) }}</td><td>—</td></tr>
      <tr v-if="frontend"><td>前端自动布局</td><td>{{ duration(frontend.graphLayoutMs) }}</td><td>—</td></tr>
      <tr v-if="frontend"><td>前端响应后到首屏渲染</td><td>{{ duration(frontend.frontendPostResponseMs) }}</td><td>—</td></tr>
    </tbody></table>
  </section>
  <div v-else class="tab-panel"><span class="empty-mark" aria-hidden="true">◇</span><p>完成一次识别后，可查看全链路耗时分析。</p></div>
</template>
