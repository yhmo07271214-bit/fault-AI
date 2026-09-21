<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { resolveFaultDraftNode, isFaultDraftNodeModified, type FaultNodeEditCommand } from '../../editor/faultDraftNodeResolver'
import type { FaultEditorIdentityState } from '../../editor/faultEditorIdentity'
import { aggregateReviewTasks, type ReviewTask } from '../../review/reviewTaskAggregator'
import { getReviewResolutionPolicy } from '../../editor/reviewResolutionPolicy'
import { checkReviewTaskCompletion } from '../../editor/reviewCompletionCheck'
import { validateFaultEditorDraft } from '../../editor/faultEditorValidation'
import type { Evidence, FaultIsolationDraft } from '../../types/fault'
import type { FaultDraftGraphEdge, FaultDraftGraphNode } from '../../graph/faultDraftGraphMapper'
import type { FaultGraphSelection } from './faultSelection'
import { resolveBranch, resolveBranchTargetDisplay } from '../../editor/faultEditorBranches'

const props = withDefaults(defineProps<{ draft: FaultIsolationDraft | null; originalDraft?: FaultIsolationDraft | null; identities?: FaultEditorIdentityState; selection: FaultGraphSelection | null; reviewTask?: ReviewTask | null; editing?: boolean }>(), { originalDraft: null, identities: undefined, reviewTask: null, editing: false })
const emit = defineEmits<{ highlight: [evidence: Evidence[]]; applyNodeEdit: [command: FaultNodeEditCommand]; deleteNode: [nodeId: string]; setAnswerType: [questionId: string, type: 'YES_NO' | 'CHOICES']; addChoice: [questionId: string]; updateChoice: [branchId: string, text: string]; removeChoice: [branchId: string]; disconnectBranch: [branchId: string]; reconnectBranch: [branchId: string]; resolveReview: [task: ReviewTask]; pendingChange: [dirty: boolean] }>()
const reviewTasks = computed(() => props.draft ? aggregateReviewTasks(props.draft) : [])
const actionText = ref(''); const questionText = ref(''); const endHeading = ref(''); const endActionTexts = ref<string[]>([])

function reviewTaskForEdge(edge: FaultDraftGraphEdge) {
  if (edge.kind !== 'branch') return undefined
  const branchKey = edge.branchKey === 'YES' ? '0' : edge.branchKey === 'NO' ? '1' : edge.branchKey?.replace('CHOICE::', '')
  return reviewTasks.value.find((task) => task.targetType === 'BRANCH' && task.targetStepId === edge.sourceStepId && task.targetBranchKey === branchKey)
}
const selectedDetails = computed(() => {
  if (!props.selection) return null
  if (props.selection.type === 'node') {
    const node: FaultDraftGraphNode = props.selection.value
    const task = node.belongToStepId ? reviewTasks.value.find((item) => item.targetType === 'STEP' && item.targetStepId === node.belongToStepId) : undefined
    return { heading: task?.title ?? ({ action: 'Action', question: 'Question', end: 'End', 'unresolved-placeholder': '后续目标待确认' }[node.kind]), lines: [task ? `类型：${task.targetType}` : null, task ? `状态：${task.status}` : `状态：${node.reviewStatus}`, node.sourceRefs.length === 0 ? '来源：人工新增' : null, node.kind === 'question' ? `来源类型：${node.sourceType}` : null, node.kind === 'unresolved-placeholder' && node.candidateStepIds?.length ? `候选目标：${node.candidateStepIds.join('、')}` : null].filter(Boolean), content: task?.summary ?? node.detail, issues: task?.issues ?? node.reviewIssues, evidence: task?.sourceRefs ?? node.sourceRefs, task }
  }
  const edge: FaultDraftGraphEdge = props.selection.value; const task = reviewTaskForEdge(edge)
  const branch = props.draft && props.identities && edge.branchId ? resolveBranch(props.draft, props.identities, edge.branchId) : null
  const target = branch && props.draft ? resolveBranchTargetDisplay(props.draft, branch.link) : '已连接目标'
  return { heading: task?.title ?? (edge.label === 'Yes' || edge.label === 'No' ? edge.label : 'Choice'), lines: [task ? '类型：BRANCH' : null, task ? `状态：${task.status}` : `状态：${edge.reviewStatus}`, edge.sourceCondition ? `原始条件：${edge.sourceCondition}` : null, `目标：${target}`].filter(Boolean), content: task?.summary ?? target, issues: task?.issues ?? edge.reviewIssues, evidence: task?.sourceRefs ?? edge.sourceRefs, task }
})
const activeReviewTask = computed(() => props.reviewTask ?? selectedDetails.value?.task ?? null)
const reviewPolicy = computed(() => activeReviewTask.value ? getReviewResolutionPolicy(activeReviewTask.value) : null)
const reviewCompletion = computed(() => activeReviewTask.value && props.draft
  ? checkReviewTaskCompletion(activeReviewTask.value, props.draft, props.originalDraft, validateFaultEditorDraft(props.draft))
  : { satisfied: false, reason: '' })
const editableNode = computed(() => {
  if (!props.editing || !props.draft || props.selection?.type !== 'node') return null
  const resolved = resolveFaultDraftNode(props.draft, props.selection.value.id, props.identities)
  // A Q visual node may survive a future structural edit while its business Question is gone.
  // Do not turn that placeholder into an editable form that can never be applied.
  return resolved?.kind === 'question' && !resolved.question ? null : resolved
})
const selectedMissingBusinessNode = computed(() => {
  if (!props.editing || props.selection?.type !== 'node') return false
  const kind = props.selection.value.kind
  return (kind === 'action' || kind === 'question' || kind === 'end') && !editableNode.value
})
const selectedNodeModified = computed(() => props.draft && props.selection?.type === 'node' ? isFaultDraftNodeModified(props.selection.value.id, props.draft, props.originalDraft, props.identities) : false)
const branchEditor = computed(() => props.draft && props.identities && props.editing && props.selection?.type === 'edge' && props.selection.value.kind === 'branch' && props.selection.value.branchId ? resolveBranch(props.draft, props.identities, props.selection.value.branchId) : null)
const branchTargetDisplay = computed(() => props.draft && branchEditor.value ? resolveBranchTargetDisplay(props.draft, branchEditor.value.link) : '未连接')
const branchText = ref('')
const formDirty = computed(() => {
  const resolved = editableNode.value
  if (!resolved) return false
  if (resolved.kind === 'action') return actionText.value !== resolved.action.text
  if (resolved.kind === 'question') return normalizeQuestion(questionText.value) !== resolved.question?.text
  return endHeading.value !== resolved.end.heading || endActionTexts.value.some((text, index) => text !== resolved.end.actions[index]?.text)
})
function normalizeQuestion(text: string) { return text.trim() ? text : null }
function loadForm() {
  const resolved = editableNode.value
  if (!resolved) { actionText.value = ''; questionText.value = ''; endHeading.value = ''; endActionTexts.value = []; return }
  if (resolved.kind === 'action') { actionText.value = resolved.action.text; return }
  if (resolved.kind === 'question') { questionText.value = resolved.question?.text ?? ''; return }
  endHeading.value = resolved.end.heading; endActionTexts.value = resolved.end.actions.map((action) => action.text)
}
function apply() {
  const resolved = editableNode.value
  if (!resolved || !formDirty.value) return
  if (resolved.kind === 'action') emit('applyNodeEdit', { kind: 'action', nodeId: resolved.nodeId, text: actionText.value })
  else if (resolved.kind === 'question') emit('applyNodeEdit', { kind: 'question', nodeId: resolved.nodeId, text: questionText.value })
  else emit('applyNodeEdit', { kind: 'end', nodeId: resolved.nodeId, heading: endHeading.value, actionTexts: [...endActionTexts.value] })
}
function addEndAction() { endActionTexts.value = [...endActionTexts.value, ''] }
function removeEndAction(index: number) { endActionTexts.value = endActionTexts.value.filter((_, current) => current !== index) }
function updateChoiceFromEvent(branchId: string, event: Event) { emit('updateChoice', branchId, (event.target as HTMLInputElement).value) }
watch([() => props.draft, () => props.selection, () => props.editing], () => { loadForm(); branchText.value = branchEditor.value?.link.sourceCondition ?? '' }, { immediate: true })
watch(formDirty, (dirty) => emit('pendingChange', dirty), { immediate: true })
onUnmounted(() => emit('pendingChange', false))
</script>

<template>
  <aside class="workspace-panel inspector-panel" aria-label="属性与复核" aria-live="polite">
    <header class="panel-heading"><div><h2>属性 / 复核</h2></div><span v-if="draft" class="review-count">待复核 {{ reviewTasks.length }}</span></header>
    <section v-if="activeReviewTask" class="inspector-content review-resolution"><h3>{{ activeReviewTask.title }}</h3><p class="fault-detail-content">{{ activeReviewTask.summary }}</p><p class="fault-detail-line">复核状态：待处理</p><p class="fault-detail-line">{{ reviewPolicy?.label }}</p><button v-for="issue in activeReviewTask.issues" :key="`${issue.code}-${issue.message}`" class="fault-detail-issue" type="button" @click="emit('highlight', issue.sourceRefs)"><strong>{{ issue.code }}</strong><span>{{ issue.message }}</span></button><button v-if="activeReviewTask.sourceRefs.length" class="fault-evidence" type="button" @click="emit('highlight', activeReviewTask.sourceRefs)">定位 {{ activeReviewTask.sourceRefs.length }} 个来源</button><p v-if="reviewPolicy?.mode !== 'HUMAN_CONFIRMABLE'" class="review-completion-hint" :class="{ ready: reviewCompletion.satisfied }">{{ reviewCompletion.satisfied ? '问题已修正，可完成复核' : reviewCompletion.reason }}</p><button class="review-resolve-button" type="button" :disabled="!reviewCompletion.satisfied" @click="emit('resolveReview', activeReviewTask)">{{ reviewPolicy?.mode === 'HUMAN_CONFIRMABLE' ? '确认当前结果无误' : '完成复核' }}</button></section>
    <template v-if="editing && !selection && !activeReviewTask"><div class="inspector-empty"><span class="empty-mark" aria-hidden="true">◇</span><p>请选择 Action、Question 或 End 进行编辑。</p></div></template>
    <template v-else-if="selectedMissingBusinessNode"><div class="inspector-empty"><span class="empty-mark" aria-hidden="true">!</span><p>当前节点已不存在，请重新选择。</p></div></template>
    <template v-else-if="editableNode && selectedDetails">
      <form class="inspector-content inspector-editor" @submit.prevent="apply">
        <h3>{{ selectedDetails.heading }} <em v-if="selectedNodeModified">已人工校正</em></h3>
        <template v-if="editableNode.kind === 'action'"><label>内容<textarea v-model="actionText" rows="5" /></label></template>
        <template v-else-if="editableNode.kind === 'question'"><label>判断内容<textarea v-model="questionText" rows="5" /></label><p class="fault-detail-line">来源类型：{{ editableNode.question?.sourceType ?? '—' }}</p><fieldset class="answer-type"><legend>分支类型</legend><button type="button" :class="{ active: editableNode.step.answer?.type === 'YES_NO' }" @click="emit('setAnswerType', editableNode.nodeId.slice(3), 'YES_NO')">Yes / No</button><button type="button" :class="{ active: editableNode.step.answer?.type === 'CHOICES' }" @click="emit('setAnswerType', editableNode.nodeId.slice(3), 'CHOICES')">Choice</button></fieldset><p class="fault-detail-line">分支类型：{{ editableNode.step.answer?.type ?? '未配置' }}</p><template v-if="editableNode.step.answer?.type === 'CHOICES'"><label v-for="(choice, index) in editableNode.step.answer.choices" :key="identities?.questionBranchIds[editableNode.nodeId.slice(3)]?.[index] ?? index">选项 {{ index + 1 }}<input :value="choice.sourceCondition ?? ''" type="text" @change="updateChoiceFromEvent(identities?.questionBranchIds[editableNode.nodeId.slice(3)]?.[index] ?? '', $event)" /><button class="end-action-remove" type="button" @click="emit('removeChoice', identities?.questionBranchIds[editableNode.nodeId.slice(3)]?.[index] ?? '')">删除选项</button></label><button class="end-action-add" type="button" @click="emit('addChoice', editableNode.nodeId.slice(3))">添加选项</button></template></template>
        <template v-else><label>标题 / Heading<input v-model="endHeading" type="text" /></label><template v-if="endActionTexts.length"><label v-for="(_, index) in endActionTexts" :key="index">结束动作 {{ index + 1 }}<textarea v-model="endActionTexts[index]" rows="3" /><button class="end-action-remove" type="button" @click="removeEndAction(index)">删除该动作</button></label></template><p v-else class="fault-detail-line">结束动作：无</p><button class="end-action-add" type="button" @click="addEndAction">添加结束动作</button></template>
        <p v-for="line in selectedDetails.lines" :key="String(line)" class="fault-detail-line">{{ line }}</p>
        <details v-if="selectedDetails.task && selectedDetails.issues.length" class="fault-diagnostics" open><summary>Review Task · {{ selectedDetails.issues.length }} 项</summary><button v-for="issue in selectedDetails.issues" :key="`${issue.code}-${issue.message}`" class="fault-detail-issue" type="button" @click="emit('highlight', issue.sourceRefs)"><strong>{{ issue.code }}</strong><span>{{ issue.message }}</span><span v-if="issue.relatedText">附加动作：{{ issue.relatedText }}</span></button></details>
        <button v-else v-for="issue in selectedDetails.issues" :key="`${issue.code}-${issue.message}`" class="fault-detail-issue" type="button" @click="emit('highlight', issue.sourceRefs)"><strong>{{ issue.code }}</strong><span>{{ issue.message }}</span></button>
        <button v-if="selectedDetails.evidence.length" class="fault-evidence" type="button" @click="emit('highlight', selectedDetails.evidence)">定位 {{ selectedDetails.evidence.length }} 个来源</button>
        <div class="inspector-editor-actions"><button class="danger" type="button" @click="emit('deleteNode', editableNode.nodeId)">删除</button><span /><button type="button" :disabled="!formDirty" @click="loadForm">取消</button><button type="submit" :disabled="!formDirty">应用</button></div>
      </form>
    </template>
    <template v-else-if="branchEditor && selectedDetails"><div class="inspector-content inspector-editor"><h3>{{ selectedDetails.heading }}</h3><p class="fault-detail-line">目标：{{ branchTargetDisplay }}</p><template v-if="branchEditor.answer.type === 'CHOICES'"><label>选项文本<input v-model="branchText" type="text" /></label><div class="inspector-editor-actions"><button type="button" :disabled="branchText === (branchEditor.link.sourceCondition ?? '')" @click="emit('updateChoice', branchEditor.branchId, branchText)">应用选项</button><span /><button class="danger" type="button" @click="emit('removeChoice', branchEditor.branchId)">删除选项</button></div></template><div class="inspector-editor-actions"><button type="button" @click="emit('reconnectBranch', branchEditor.branchId)">重新连接</button><span /><button class="danger" type="button" @click="emit('disconnectBranch', branchEditor.branchId)">删除连线</button></div></div></template>
    <template v-else-if="selectedDetails"><div class="inspector-content"><h3>{{ selectedDetails.heading }}</h3><p class="fault-detail-content">{{ selectedDetails.content }}</p><p v-for="line in selectedDetails.lines" :key="String(line)" class="fault-detail-line">{{ line }}</p><details v-if="selectedDetails.task && selectedDetails.issues.length" class="fault-diagnostics" open><summary>Review Task · {{ selectedDetails.issues.length }} 项</summary><button v-for="issue in selectedDetails.issues" :key="`${issue.code}-${issue.message}`" class="fault-detail-issue" type="button" @click="emit('highlight', issue.sourceRefs)"><strong>{{ issue.code }}</strong><span>{{ issue.message }}</span><span v-if="issue.relatedText">附加动作：{{ issue.relatedText }}</span></button></details><button v-else v-for="issue in selectedDetails.issues" :key="`${issue.code}-${issue.message}`" class="fault-detail-issue" type="button" @click="emit('highlight', issue.sourceRefs)"><strong>{{ issue.code }}</strong><span>{{ issue.message }}</span></button><button v-if="selectedDetails.evidence.length" class="fault-evidence" type="button" @click="emit('highlight', selectedDetails.evidence)">定位 {{ selectedDetails.evidence.length }} 个来源</button></div></template>
    <div v-else class="inspector-empty"><span class="empty-mark" aria-hidden="true">◇</span><p>{{ draft ? '选择 Action、Question、Branch 或 End，查看属性、复核与 Word 来源。' : '识别完成后可在此查看当前选中对象。' }}</p></div>
  </aside>
</template>

<style>
.inspector-editor { display: grid; gap: 10px; }
.inspector-editor h3 { display: flex; align-items: center; gap: 7px; }
.inspector-editor h3 em { padding: 3px 6px; color: #92400e; border-radius: 4px; background: #fffbeb; font-size: .7rem; font-style: normal; }
.inspector-editor label { display: grid; gap: 5px; color: #334155; font-size: .78rem; font-weight: 600; }
.inspector-editor input, .inspector-editor textarea { width: 100%; box-sizing: border-box; padding: 7px 8px; color: #1e293b; border: 1px solid #bfdbfe; border-radius: 5px; background: #fff; font: inherit; font-weight: 400; resize: vertical; }
.inspector-editor input:focus, .inspector-editor textarea:focus { outline: 2px solid #bfdbfe; border-color: #3b82f6; }
.inspector-editor-actions { display: flex; justify-content: end; gap: 7px; }
.inspector-editor-actions button { padding: 5px 9px; border: 1px solid #93c5fd; border-radius: 5px; background: #fff; color: #1d4ed8; cursor: pointer; }
.inspector-editor-actions button[type="submit"] { color: #fff; border-color: #2563eb; background: #2563eb; }
.inspector-editor-actions span { flex: 1; }.inspector-editor-actions .danger, .end-action-remove { color: #b91c1c; border-color: #fecaca; background: #fff1f2; }
.end-action-add, .end-action-remove { justify-self: start; padding: 4px 6px; border: 1px solid #93c5fd; border-radius: 4px; cursor: pointer; font: inherit; font-size: .72rem; }
.answer-type { display: flex; flex-wrap: wrap; gap: 6px; margin: 0; padding: 7px; border: 1px solid #dbeafe; border-radius: 5px; }.answer-type legend { width: 100%; color: #475569; font-size: .75rem; }.answer-type button { padding: 4px 7px; color: #1d4ed8; border: 1px solid #93c5fd; border-radius: 4px; background: #fff; cursor: pointer; font: inherit; font-size: .73rem; }.answer-type button.active { color: #fff; border-color: #2563eb; background: #2563eb; }
.inspector-editor-actions button:disabled { opacity: .5; cursor: not-allowed; }
.review-resolution { display: grid; gap: 8px; border-bottom: 1px solid #dbeafe; }.review-resolution h3 { margin: 0; }.review-completion-hint { margin: 0; color: #b45309; font-size: .78rem; }.review-completion-hint.ready { color: #047857; }.review-resolve-button { justify-self: start; padding: 6px 9px; color: #fff; border: 1px solid #2563eb; border-radius: 5px; background: #2563eb; cursor: pointer; font: inherit; font-weight: 700; }.review-resolve-button:disabled { color: #64748b; border-color: #cbd5e1; background: #e2e8f0; cursor: not-allowed; }
</style>
