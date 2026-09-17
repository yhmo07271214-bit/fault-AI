<script setup lang="ts">
import CanonicalGraph from './CanonicalGraph.vue'
import type { CanonicalFaultFlow, Evidence } from '../types/fault'

defineProps<{ flow: CanonicalFaultFlow }>()
const emit = defineEmits<{ highlight: [evidence: Evidence[]] }>()

function percent(value: number | null) {
  return value === null ? '—' : `${Math.round(value * 100)}%`
}
</script>

<template>
  <section class="canonical-flow">
    <p class="canonical-entry">状态：<strong>{{ flow.status }}</strong> · 待复核 {{ flow.reviewIssues.length }} 项 · Entry Step：<strong>{{ flow.entryStepId }}</strong></p>
    <CanonicalGraph :flow="flow" @highlight="emit('highlight', $event)" />
    <article v-for="step in flow.steps" :key="step.id" class="semantic-step" @click="emit('highlight', step.sourceRefs)">
      <header><strong>{{ step.id }}</strong><span>{{ step.derived ? '派生节点' : '基础节点' }} · {{ step.reviewStatus }} · {{ percent(step.confidence) }}</span></header>
      <p v-if="step.derived && step.derivation" class="semantic-row"><b>派生来源</b><span>{{ step.derivation.sourceBranchId }} → {{ step.derivation.baseStepId }}；{{ step.derivation.transitionAction }}</span></p>
      <p class="semantic-row"><b>Action</b><span>{{ step.action.text }}</span></p>
      <p class="semantic-row"><b>Decision · {{ step.decision.type }}</b><span>{{ step.decision.questionText }}</span></p>
      <div v-for="branch in step.branches" :key="branch.id" class="branch-row" @click.stop="emit('highlight', branch.sourceRefs)"><b>{{ branch.condition || '条件待人工确认' }}</b><span>→ {{ branch.target.type === 'end' ? 'End' : branch.target.type === 'step' ? 'Step' : '待确认目标' }}：{{ branch.target.id ?? (branch.target.candidateTargets.join(' / ') || '未确定') }} · {{ branch.reviewStatus }} · {{ percent(branch.confidence) }}</span><p v-for="issue in branch.reviewIssues" :key="`${issue.code}-${issue.message}`" class="draft-issue blocking">REVIEW_REQUIRED · {{ issue.code }}：{{ issue.message }}</p></div>
    </article>
    <article v-for="end in flow.ends" :key="end.id" class="semantic-step canonical-end" @click="emit('highlight', end.sourceRefs)"><header><strong>{{ end.id }}</strong><span>End</span></header><p class="semantic-row"><b>最终处置</b><span>{{ end.actionText }}</span></p></article>
    <p v-for="issue in flow.issues" :key="issue" class="draft-issue">{{ issue }}</p>
    <button v-for="issue in flow.reviewIssues" :key="`${issue.code}-${issue.stepId}-${issue.branchIndex}-${issue.message}`" class="semantic-issue-card" type="button" @click="emit('highlight', issue.sourceRefs)"><strong>REVIEW_REQUIRED · {{ issue.code }}</strong><span>{{ issue.message }}</span></button>
    <details class="json-view"><summary>Canonical Fingerprint</summary><pre>{{ flow.fingerprint }}</pre></details>
    <details class="json-view"><summary>Canonical Fault Flow JSON</summary><pre>{{ JSON.stringify(flow, null, 2) }}</pre></details>
  </section>
</template>
