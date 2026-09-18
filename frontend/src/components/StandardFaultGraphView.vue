<script setup lang="ts">
import { computed, ref } from 'vue'
import { mapFaultDraftToGraph, type FaultDraftGraphEdge, type FaultDraftGraphNode } from '../graph/faultDraftGraphMapper'
import { aggregateReviewTasks, type ReviewTask } from '../review/reviewTaskAggregator'
import type { Evidence, FaultIsolationDraft } from '../types/fault'

const props = defineProps<{ draft: FaultIsolationDraft }>()
const emit = defineEmits<{ highlight: [evidence: Evidence[]] }>()
const graph = computed(() => mapFaultDraftToGraph(props.draft))
const reviewTasks = computed(() => aggregateReviewTasks(props.draft))
const selected = ref<{ type: 'node'; value: FaultDraftGraphNode } | { type: 'edge'; value: FaultDraftGraphEdge } | null>(null)

const selectedDetails = computed(() => {
  if (!selected.value) return null
  if (selected.value.type === 'node') {
    const node = selected.value.value
    const task = node.belongToStepId ? reviewTasks.value.find((item) => item.targetType === 'STEP' && item.targetStepId === node.belongToStepId) : undefined
    return {
      heading: task?.title ?? (node.kind === 'action' ? 'Action' : node.kind === 'question' ? 'Question' : node.kind === 'end' ? 'End' : '后续目标待确认'),
      lines: [
        task ? `类型：${task.targetType === 'STEP' ? 'Step' : task.targetType}` : null,
        task ? `状态：${task.status}` : null,
        `所属 Step：${node.belongToStepId ?? '—'}`,
        node.kind === 'question' ? `来源类型：${node.sourceType}` : null,
        node.kind === 'unresolved-placeholder' && node.candidateStepIds?.length ? `候选目标：${node.candidateStepIds.join('、')}` : null,
        task ? null : `状态：${node.reviewStatus}`,
      ].filter(Boolean),
      content: task?.summary ?? node.detail,
      issues: task?.issues ?? node.reviewIssues,
      evidence: task?.sourceRefs ?? node.sourceRefs,
      task,
    }
  }
  const edge = selected.value.value
  const task = reviewTaskForEdge(edge)
  return {
    heading: task?.title ?? (edge.label === 'Yes' || edge.label === 'No' ? edge.label : 'Choice'),
    lines: [
      task ? '类型：Branch' : null,
      task ? `状态：${task.status}` : null,
      edge.sourceCondition ? `原始条件：${edge.sourceCondition}` : null,
      `目标：${edge.to}`,
      task ? null : `状态：${edge.reviewStatus}`,
    ].filter(Boolean),
    content: task?.summary ?? edge.to,
    issues: task?.issues ?? edge.reviewIssues,
    evidence: task?.sourceRefs ?? edge.sourceRefs,
    task,
  }
})

function reviewTaskForEdge(edge: FaultDraftGraphEdge) {
  if (edge.kind !== 'branch') return undefined
  const match = /^EDGE::BRANCH::(.+)::(YES|NO|CHOICE::\d+)$/.exec(edge.id)
  if (!match) return undefined
  const branchKey = match[2] === 'YES' ? '0' : match[2] === 'NO' ? '1' : match[2].replace('CHOICE::', '')
  const sourceStepId = match[1]
  return reviewTasks.value.find((task) => task.targetType === 'BRANCH'
    && task.targetStepId === sourceStepId && task.targetBranchKey === branchKey)
}

function selectNode(node: FaultDraftGraphNode) {
  selected.value = { type: 'node', value: node }
  emit('highlight', node.sourceRefs)
}
function selectEdge(edge: FaultDraftGraphEdge) {
  selected.value = { type: 'edge', value: edge }
  emit('highlight', edge.sourceRefs)
}
function path(edge: FaultDraftGraphEdge) {
  const from = graph.value.nodes.find((node) => node.id === edge.from)!
  const to = graph.value.nodes.find((node) => node.id === edge.to)!
  const startX = from.x; const startY = from.y + 47; const endX = to.x; const endY = to.y - 47
  if (edge.backEdge) {
    const routeX = 34 + edge.backRoute * 32
    return `M ${startX} ${startY} C ${routeX} ${startY + 48}, ${routeX} ${endY - 48}, ${endX} ${endY}`
  }
  const bend = Math.max(36, (endY - startY) / 2)
  return `M ${startX} ${startY} C ${startX} ${startY + bend}, ${endX} ${endY - bend}, ${endX} ${endY}`
}
function labelPosition(edge: FaultDraftGraphEdge) {
  const from = graph.value.nodes.find((node) => node.id === edge.from)!
  const to = graph.value.nodes.find((node) => node.id === edge.to)!
  return edge.backEdge ? { x: 44 + edge.backRoute * 32, y: (from.y + to.y) / 2 } : { x: (from.x + to.x) / 2 + 8, y: (from.y + to.y) / 2 }
}
</script>

<template>
  <section class="standard-fault-view">
    <p class="fault-summary">标准 Fault 流程已生成 · <strong>{{ draft.status }}</strong><span>Steps: {{ draft.isolationSteps.length }} · Ends: {{ draft.procedureEnds.length }} · 待复核: {{ reviewTasks.length }}</span></p>
    <div class="standard-fault-layout">
      <div class="fault-graph-wrap">
        <div class="fault-graph" :style="{ width: `${graph.width}px`, height: `${graph.height}px` }">
          <svg class="graph-lines" :width="graph.width" :height="graph.height" aria-hidden="true">
            <defs><marker id="fault-draft-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M 0 0 L 10 5 L 0 10 z" fill="#77aeea" /></marker></defs>
            <g v-for="edge in graph.edges" :key="edge.id" class="fault-graph-edge" :class="{ review: edge.reviewStatus === 'REVIEW_REQUIRED', back: edge.backEdge }" @click="selectEdge(edge)">
              <path :d="path(edge)" marker-end="url(#fault-draft-arrow)" />
              <text v-if="edge.label" :x="labelPosition(edge).x" :y="labelPosition(edge).y">{{ edge.label }}{{ edge.reviewStatus === 'REVIEW_REQUIRED' ? ' ⚠' : '' }}</text>
            </g>
          </svg>
          <button v-for="node in graph.nodes" :key="node.id" class="fault-graph-node" :class="[node.kind, { review: node.reviewStatus === 'REVIEW_REQUIRED' }]" type="button" :style="{ left: `${node.x - 94}px`, top: `${node.y - 45}px` }" @click="selectNode(node)">
            <strong>{{ node.title }}<em v-if="node.reviewStatus === 'REVIEW_REQUIRED'">⚠</em></strong>
            <span>{{ node.detail }}</span>
          </button>
        </div>
      </div>
      <aside class="fault-detail" aria-live="polite">
        <template v-if="selectedDetails">
          <h3>{{ selectedDetails.heading }}</h3>
          <p class="fault-detail-content">{{ selectedDetails.content }}</p>
          <p v-for="line in selectedDetails.lines" :key="String(line)" class="fault-detail-line">{{ line }}</p>
          <details v-if="selectedDetails.task && selectedDetails.issues.length" class="fault-diagnostics">
            <summary>诊断信息（{{ selectedDetails.issues.length }}）</summary>
            <button v-for="issue in selectedDetails.issues" :key="`${issue.code}-${issue.message}`" class="fault-detail-issue" type="button" @click="emit('highlight', issue.sourceRefs)">
              <strong>{{ issue.code }}</strong><span>{{ issue.message }}</span><span v-if="issue.relatedText">附加动作：{{ issue.relatedText }}</span>
            </button>
          </details>
          <button v-else v-for="issue in selectedDetails.issues" :key="`${issue.code}-${issue.message}`" class="fault-detail-issue" type="button" @click="emit('highlight', issue.sourceRefs)">
            <strong>{{ issue.code }}</strong><span>{{ issue.message }}</span><span v-if="issue.relatedText">附加动作：{{ issue.relatedText }}</span>
          </button>
          <button v-if="selectedDetails.evidence.length" class="fault-evidence" type="button" @click="emit('highlight', selectedDetails.evidence)">高亮 {{ selectedDetails.evidence.length }} 个 Word 来源</button>
        </template>
        <p v-else>选择 Action、Question、Branch 或 End 查看详情与 Word 来源。</p>
      </aside>
    </div>
  </section>
</template>
