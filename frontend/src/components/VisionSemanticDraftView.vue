<script setup lang="ts">
import type { VisionFaultSemanticDraft, VisionSourceRegion } from '../types/fault'
const props = defineProps<{ draft: VisionFaultSemanticDraft; rawModelResponse: string }>()
const emit = defineEmits<{ highlight: [regions: string[]] }>()
function regions(ids: string[]) { emit('highlight', ids) }
function targetLabel(type: string, id: string | null) { return type === 'step' ? `→ ${id}` : type === 'end' ? `→ End ${id}` : '→ 待人工确认' }
</script>

<template>
  <section class="semantic-draft vision-semantic-draft">
    <div class="draft-heading"><div><span>状态</span><strong>{{ draft.status }}</strong></div><div><span>流程概要</span><strong>{{ draft.documentSummary || '未识别' }}</strong></div></div>
    <p class="canonical-entry">入口 Step：{{ draft.entryStepId || '待人工确认' }} · 区域：{{ draft.sourceRegions.length }}</p>
    <article v-for="step in draft.steps" :key="step.id" class="semantic-step" @click="regions(step.sourceRegions)">
      <header><strong>{{ step.id }}</strong><span>{{ step.subject || '未识别主题' }}</span></header>
      <p v-for="(action, index) in step.actions" :key="index" class="semantic-row" @click.stop="regions(action.sourceRegions)"><b>Action</b><span>{{ action.text }}</span></p>
      <p class="semantic-row" @click.stop="regions(step.decision.sourceRegions)"><b>Decision · {{ step.decision.type }}</b><span>{{ step.decision.question || '—' }}</span></p>
      <div v-for="(branch, index) in step.branches" :key="index" class="branch-row" @click.stop="regions(branch.sourceRegions)"><b>{{ branch.condition || '条件待确认' }} {{ branch.answerRole ? `(${branch.answerRole})` : '' }}</b><span>{{ targetLabel(branch.target.type, branch.target.refId) }}</span><button v-if="branch.transitionAction" class="transition-action" type="button" @click.stop="regions(branch.transitionAction.sourceRegions)">过渡动作：{{ branch.transitionAction.text }}</button></div>
    </article>
    <article v-for="end in draft.procedureEnds" :key="end.id" class="semantic-step canonical-end" @click="regions(end.sourceRegions)"><header><strong>{{ end.id }}</strong><span>End</span></header><p class="semantic-row"><b>结果</b><span>{{ end.text || '流程结束' }}</span></p></article>
    <button v-for="issue in draft.reviewIssues" :key="`${issue.code}-${issue.message}`" class="semantic-issue-card" type="button" @click="regions(issue.sourceRegions)"><strong>{{ issue.severity }} · {{ issue.code }}</strong><span>{{ issue.message }}</span></button>
    <details class="json-view"><summary>Vision Semantic JSON</summary><pre>{{ rawModelResponse }}</pre></details>
  </section>
</template>
