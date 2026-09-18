<script setup lang="ts">
import type { Evidence, FaultIsolationDraft } from '../types/fault'

defineProps<{ draft: FaultIsolationDraft }>()
const emit = defineEmits<{ highlight: [evidence: Evidence[]] }>()
</script>

<template>
  <section class="canonical-flow">
    <p class="canonical-entry">状态：<strong>{{ draft.status }}</strong> · 待复核 {{ draft.reviewIssues.length }} 项 · Entry Step：<strong>{{ draft.entryStepId }}</strong></p>
    <button v-for="issue in draft.reviewIssues" :key="`${issue.code}-${issue.sourceSemanticStepId}-${issue.branchIndex}-${issue.message}`" class="semantic-issue-card" type="button" @click="emit('highlight', issue.sourceRefs)">
      <strong>REVIEW_REQUIRED · {{ issue.code }}</strong><span>{{ issue.message }}</span>
    </button>
    <details class="json-view"><summary>Fault Isolation Draft Fingerprint</summary><pre>{{ draft.fingerprint }}</pre></details>
    <details class="json-view" open><summary>Fault XSD Draft JSON</summary><pre>{{ JSON.stringify(draft, null, 2) }}</pre></details>
  </section>
</template>
