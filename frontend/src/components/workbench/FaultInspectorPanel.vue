<script setup lang="ts">
import { computed } from 'vue'
import { aggregateReviewTasks } from '../../review/reviewTaskAggregator'
import type { Evidence, FaultIsolationDraft } from '../../types/fault'
import type { FaultDraftGraphEdge, FaultDraftGraphNode } from '../../graph/faultDraftGraphMapper'
import type { FaultGraphSelection } from './faultSelection'

const props = defineProps<{ draft: FaultIsolationDraft | null; selection: FaultGraphSelection | null }>()
const emit = defineEmits<{ highlight: [evidence: Evidence[]] }>()
const reviewTasks = computed(() => props.draft ? aggregateReviewTasks(props.draft) : [])

function reviewTaskForEdge(edge: FaultDraftGraphEdge) {
  if (edge.kind !== 'branch') return undefined
  const match = /^EDGE::BRANCH::(.+)::(YES|NO|CHOICE::\d+)$/.exec(edge.id)
  if (!match) return undefined
  const branchKey = match[2] === 'YES' ? '0' : match[2] === 'NO' ? '1' : match[2].replace('CHOICE::', '')
  return reviewTasks.value.find((task) => task.targetType === 'BRANCH'
    && task.targetStepId === match[1] && task.targetBranchKey === branchKey)
}

const selectedDetails = computed(() => {
  if (!props.selection) return null
  if (props.selection.type === 'node') {
    const node: FaultDraftGraphNode = props.selection.value
    const task = node.belongToStepId ? reviewTasks.value.find((item) => item.targetType === 'STEP' && item.targetStepId === node.belongToStepId) : undefined
    return {
      heading: task?.title ?? ({ action: 'Action', question: 'Question', end: 'End', 'unresolved-placeholder': '后续目标待确认' }[node.kind]),
      lines: [task ? `类型：${task.targetType}` : null, task ? `状态：${task.status}` : `状态：${node.reviewStatus}`, `所属 Step：${node.belongToStepId ?? '—'}`, node.kind === 'question' ? `来源类型：${node.sourceType}` : null, node.kind === 'unresolved-placeholder' && node.candidateStepIds?.length ? `候选目标：${node.candidateStepIds.join('、')}` : null].filter(Boolean),
      content: task?.summary ?? node.detail,
      issues: task?.issues ?? node.reviewIssues,
      evidence: task?.sourceRefs ?? node.sourceRefs,
      task,
    }
  }
  const edge: FaultDraftGraphEdge = props.selection.value
  const task = reviewTaskForEdge(edge)
  return {
    heading: task?.title ?? (edge.label === 'Yes' || edge.label === 'No' ? edge.label : 'Choice'),
    lines: [task ? '类型：BRANCH' : null, task ? `状态：${task.status}` : `状态：${edge.reviewStatus}`, edge.sourceCondition ? `原始条件：${edge.sourceCondition}` : null, `目标：${edge.to}`].filter(Boolean),
    content: task?.summary ?? edge.to,
    issues: task?.issues ?? edge.reviewIssues,
    evidence: task?.sourceRefs ?? edge.sourceRefs,
    task,
  }
})
</script>

<template>
  <aside class="workspace-panel inspector-panel" aria-label="属性与复核" aria-live="polite">
    <header class="panel-heading"><div><h2>属性 / 复核</h2></div><span v-if="draft" class="review-count">待复核 {{ reviewTasks.length }}</span></header>
    <template v-if="selectedDetails">
      <div class="inspector-content">
        <h3>{{ selectedDetails.heading }}</h3>
        <p class="fault-detail-content">{{ selectedDetails.content }}</p>
        <p v-for="line in selectedDetails.lines" :key="String(line)" class="fault-detail-line">{{ line }}</p>
        <details v-if="selectedDetails.task && selectedDetails.issues.length" class="fault-diagnostics" open>
          <summary>Review Task · {{ selectedDetails.issues.length }} 项</summary>
          <button v-for="issue in selectedDetails.issues" :key="`${issue.code}-${issue.message}`" class="fault-detail-issue" type="button" @click="emit('highlight', issue.sourceRefs)"><strong>{{ issue.code }}</strong><span>{{ issue.message }}</span><span v-if="issue.relatedText">附加动作：{{ issue.relatedText }}</span></button>
        </details>
        <button v-else v-for="issue in selectedDetails.issues" :key="`${issue.code}-${issue.message}`" class="fault-detail-issue" type="button" @click="emit('highlight', issue.sourceRefs)"><strong>{{ issue.code }}</strong><span>{{ issue.message }}</span></button>
        <button v-if="selectedDetails.evidence.length" class="fault-evidence" type="button" @click="emit('highlight', selectedDetails.evidence)">定位 {{ selectedDetails.evidence.length }} 个 Word 来源</button>
      </div>
    </template>
    <div v-else class="inspector-empty"><span class="empty-mark" aria-hidden="true">◇</span><p>{{ draft ? '选择 Action、Question、Branch 或 End，查看属性、复核与 Word 来源。' : '识别完成后可在此查看当前选中对象。' }}</p></div>
  </aside>
</template>
