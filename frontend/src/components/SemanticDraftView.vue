<script setup lang="ts">
import type { Evidence, FaultSemanticDraft, LogicalStep, SemanticBranch } from '../types/fault'

defineProps<{ draft: FaultSemanticDraft; rawModelResponse: string; semanticTopologyFingerprint: string }>()
const emit = defineEmits<{ highlight: [evidence: Evidence[]] }>()

function percent(value: number | null) {
  return value === null ? '—' : `${Math.round(value * 100)}%`
}

function stepEvidence(step: LogicalStep) {
  return [
    ...(step.subject?.evidence ?? []),
    ...step.action.evidence,
    ...step.decision.evidence,
    ...step.context.flatMap((item) => item.evidence),
    ...step.branches.flatMap((branch) => branch.evidence),
  ]
}

function targetLabel(branch: SemanticBranch) {
  return branch.target.type === 'step' ? `→ ${branch.target.stepId}` : `→ End：${branch.target.text ?? '依据原文结束'}`
}
</script>

<template>
  <section class="semantic-draft">
    <div class="draft-heading">
      <div><span>Fault Code</span><strong>{{ draft.documentSummary.faultCode ?? '未识别' }}</strong></div>
      <div><span>Fault Description</span><strong>{{ draft.documentSummary.faultDescription ?? '未识别' }}</strong></div>
    </div>
    <article v-for="step in draft.steps" :key="step.id" class="semantic-step" @click="emit('highlight', stepEvidence(step))">
      <header><strong>{{ step.sourceStepLabel ?? step.id }}</strong><span>稳定 ID：{{ step.id }}</span><em>{{ percent(step.confidence) }}</em></header>
      <p v-if="step.subject" class="semantic-row"><b>Subject</b><span>{{ step.subject.text }}</span></p>
      <p class="semantic-row"><b>Action</b><span>{{ step.action.text }}</span></p>
      <p class="semantic-row"><b>Decision · {{ step.decision.type }}</b><span>{{ step.decision.question ?? '—' }}</span></p>
      <p v-if="step.decision.criterion" class="semantic-row"><b>Criterion</b><span>{{ step.decision.criterion }}</span></p>
      <p v-for="item in step.context" :key="`${item.role}-${item.text}`" class="semantic-row"><b>Context · {{ item.role }}</b><span>{{ item.text }}</span></p>
      <div v-for="(branch, index) in step.branches" :key="`${step.id}-${index}-${branch.target.type}-${branch.target.stepId ?? branch.target.text ?? ''}`" class="branch-row" @click.stop="emit('highlight', branch.evidence)">
        <b>{{ branch.condition }}</b><span>{{ targetLabel(branch) }}</span><em>{{ percent(branch.confidence) }}</em>
        <button v-if="branch.transitionAction" class="transition-action" type="button" @click.stop="emit('highlight', branch.transitionAction.evidence)">过渡动作：{{ branch.transitionAction.text }}</button>
      </div>
      <p v-for="issue in step.issues" :key="issue" class="draft-issue">{{ issue }}</p>
    </article>
    <p v-for="issue in draft.issues" :key="issue" class="draft-issue">{{ issue }}</p>
    <details class="json-view"><summary>Topology Fingerprint</summary><pre>{{ semanticTopologyFingerprint }}</pre></details>
    <details class="json-view"><summary>JSON 视图</summary><pre>{{ rawModelResponse }}</pre></details>
  </section>
</template>
