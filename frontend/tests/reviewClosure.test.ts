import assert from 'node:assert/strict'
import test from 'node:test'
import { aggregateReviewTasks } from '../src/review/reviewTaskAggregator'
import { resolveReviewTask } from '../src/editor/reviewResolution'
import { validateFaultEditorDraft } from '../src/editor/faultEditorValidation'
import { useFaultEditorSession } from '../src/editor/useFaultEditorSession'
import type { FaultAnswerLinkDraft, FaultDraftReviewIssue, FaultIsolationDraft } from '../src/types/fault'

const ref = { cellId: 'CELL-1', sourceText: '原始资料' }
function issue(code: string, branchIndex: number | null, relatedText: string | null = null): FaultDraftReviewIssue {
  return { code, message: `${code} 需要复核`, sourceSemanticStepId: 'S1', branchIndex, sourceRefs: [ref], relatedText, candidateTargetIds: [] }
}
function link(overrides: Partial<FaultAnswerLinkDraft> = {}): FaultAnswerLinkDraft {
  return { sourceCondition: '条件', targetRefId: 'FSTEP-S2', targetType: 'STEP', candidateStepIds: [], reviewStatus: 'READY', reviewIssues: [], sourceRefs: [ref], ...overrides }
}
function draft(links: FaultAnswerLinkDraft[], topIssues: FaultDraftReviewIssue[] = [], unmappedItems: FaultIsolationDraft['unmappedItems'] = []): FaultIsolationDraft {
  return {
    documentSummary: { faultCode: null, faultDescription: null }, entryStepId: 'FSTEP-S1',
    isolationSteps: [
      { id: 'FSTEP-S1', sourceSemanticStepId: 'S1', actions: [{ text: '检查', sourceRefs: [ref] }], question: { text: '是否正常？', sourceType: 'EXPLICIT_QUESTION', sourceRefs: [ref] }, answer: { type: 'CHOICES', yesAnswer: null, noAnswer: null, choices: links }, reviewStatus: links.some((item) => item.reviewIssues.length) ? 'REVIEW_REQUIRED' : 'READY', reviewIssues: [], sourceRefs: [ref] },
      { id: 'FSTEP-S2', sourceSemanticStepId: 'S2', actions: [{ text: '处理', sourceRefs: [ref] }], question: null, answer: null, reviewStatus: 'READY', reviewIssues: [], sourceRefs: [ref] },
    ], procedureEnds: [], unmappedItems, reviewIssues: topIssues, sourceMap: [], status: topIssues.length || links.some((item) => item.reviewIssues.length) || unmappedItems.length ? 'REVIEW_REQUIRED' : 'READY', fingerprint: 'fixture',
  }
}

test('resolving one grouped task removes all of its raw issues only', () => {
  const first = [issue('TARGET_UNRESOLVED', 0), issue('CHOICE_TEXT_MISSING', 0), issue('UNMAPPED_BRANCH_ADDITIONAL_ACTION', 0, '附加动作')]
  const second = issue('TARGET_UNRESOLVED', 1)
  const value = draft([link({ reviewIssues: first }), link({ reviewIssues: [second] })], [...first, second])
  const task = aggregateReviewTasks(value).find((item) => item.targetBranchKey === '0')!
  resolveReviewTask(task, value)
  assert.equal(aggregateReviewTasks(value).length, 1)
  assert.equal(aggregateReviewTasks(value)[0].targetBranchKey, '1')
  assert.equal(value.isolationSteps[0].answer?.choices[1].reviewIssues.length, 1)
})

test('a user can explicitly complete a review without changing the graph', () => {
  const review = issue('BRANCH_CONDITION_AMBIGUOUS', 0)
  const value = draft([link({ reviewIssues: [review] })], [review])
  const task = aggregateReviewTasks(value)[0]
  resolveReviewTask(task, value)
  assert.equal(value.status, 'READY')
  assert.equal(aggregateReviewTasks(value).length, 0)
})

test('an unresolved branch review can be completed while validation remains independent', () => {
  const review = issue('TARGET_UNRESOLVED', 0)
  const value = draft([link({ targetRefId: null, targetType: 'UNRESOLVED', reviewIssues: [review] })], [review])
  const task = aggregateReviewTasks(value)[0]
  resolveReviewTask(task, value)
  assert.equal(aggregateReviewTasks(value).length, 0)
  assert.equal(validateFaultEditorDraft(value).validForXml, false)
})

test('resolving an unmapped branch action removes only its linked unmapped item', () => {
  const review = issue('UNMAPPED_BRANCH_ADDITIONAL_ACTION', 0, '动作 A')
  const value = draft([link({ reviewIssues: [review] })], [review], [
    { type: 'BRANCH_ADDITIONAL_ACTION', sourceSemanticStepId: 'S1', text: '动作 A', sourceRefs: [ref] },
    { type: 'BRANCH_ADDITIONAL_ACTION', sourceSemanticStepId: 'S1', text: '动作 B', sourceRefs: [ref] },
  ])
  resolveReviewTask(aggregateReviewTasks(value)[0], value)
  assert.deepEqual(value.unmappedItems.map((item) => item.text), ['动作 B'])
})

test('review READY remains independent from editor validation', () => {
  const review = issue('BRANCH_CONDITION_AMBIGUOUS', 0)
  const value = draft([link({ reviewIssues: [review] }), link({ sourceCondition: '未连接', targetRefId: null })], [review])
  resolveReviewTask(aggregateReviewTasks(value)[0], value)
  assert.equal(value.status, 'READY')
  assert.equal(validateFaultEditorDraft(value).validForXml, false)
})

test('a deleted branch can still be manually completed from its retained diagnostic', () => {
  const review = issue('TARGET_UNRESOLVED', 0)
  const value = draft([link({ targetRefId: null, reviewIssues: [review] })], [review])
  const task = aggregateReviewTasks(value)[0]
  // The graph mapper omits this disconnected edge, but the user can still close its AI review.
  resolveReviewTask(task, value)
  assert.equal(aggregateReviewTasks(value).length, 0)
  assert.equal(value.status, 'READY')
})

test('choice index drift resolves the original issue without removing another branch review', () => {
  const reviewed = issue('TARGET_UNRESOLVED', 1, '选择 B')
  const other = issue('TARGET_UNRESOLVED', 2, '选择 C')
  const value = draft([link(), link({ reviewIssues: [reviewed] }), link({ reviewIssues: [other] })], [reviewed, other])
  const task = aggregateReviewTasks(value).find((item) => item.targetBranchKey === '1')!
  value.isolationSteps[0].answer!.choices.splice(0, 1)
  value.isolationSteps[0].answer!.choices[0].reviewIssues[0].branchIndex = null
  resolveReviewTask(task, value)
  const remaining = aggregateReviewTasks(value)
  assert.equal(remaining.length, 1)
  assert.equal(remaining[0].issues[0].relatedText, '选择 C')
})

test('review resolution participates in editor undo and redo history', () => {
  const review = issue('BRANCH_CONDITION_AMBIGUOUS', 0)
  const session = useFaultEditorSession(); session.startSession(draft([link({ reviewIssues: [review] })], [review]))
  const task = aggregateReviewTasks(session.workingDraft.value!)[0]
  session.applyDraftChange('完成复核', (value) => resolveReviewTask(task, value))
  assert.equal(aggregateReviewTasks(session.workingDraft.value!).length, 0)
  session.undo(); assert.equal(aggregateReviewTasks(session.workingDraft.value!).length, 1)
  session.redo(); assert.equal(aggregateReviewTasks(session.workingDraft.value!).length, 0)
  session.resetToOriginal(); assert.equal(aggregateReviewTasks(session.workingDraft.value!).length, 1)
})
