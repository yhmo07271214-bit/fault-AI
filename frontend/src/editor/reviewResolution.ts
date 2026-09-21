import type { FaultAnswerLinkDraft, FaultDraftReviewIssue, FaultIsolationDraft, FaultUnmappedItem } from '../types/fault'
import { getReviewGroupKey, reviewTaskRawIssueKey, type ReviewTask } from '../review/reviewTaskAggregator'

export function resolveReviewTask(task: ReviewTask, draft: FaultIsolationDraft) {
  const matches = (issue: FaultDraftReviewIssue, sourceStepId = issue.sourceSemanticStepId, branchIndex = issue.branchIndex) => {
    const rawKey = reviewTaskRawIssueKey(issue, sourceStepId, branchIndex)
    if (task.rawIssueKeys.includes(rawKey)) return true
    // The backend can duplicate a locally-owned issue at the top level without a location.
    return !issue.sourceSemanticStepId && issue.branchIndex === null && task.issues.some((candidate) => candidate.code === issue.code && candidate.message === issue.message && candidate.relatedText === issue.relatedText)
  }
  draft.reviewIssues = draft.reviewIssues.filter((issue) => !matches(issue))
  for (const step of draft.isolationSteps) {
    step.reviewIssues = step.reviewIssues.filter((issue) => !matches(issue, issue.sourceSemanticStepId ?? step.sourceSemanticStepId, issue.branchIndex))
    eachLink(step.answer, (link, branchIndex) => { link.reviewIssues = link.reviewIssues.filter((issue) => !matches(issue, issue.sourceSemanticStepId ?? step.sourceSemanticStepId, issue.branchIndex ?? branchIndex)); link.reviewStatus = link.reviewIssues.length ? 'REVIEW_REQUIRED' : 'READY' })
    step.reviewStatus = step.reviewIssues.length || hasLinkReviews(step.answer) ? 'REVIEW_REQUIRED' : 'READY'
  }
  draft.unmappedItems = draft.unmappedItems.filter((item) => !isTaskUnmappedItem(task, item))
  recomputeDraftReviewStatus(draft)
}

export function recomputeDraftReviewStatus(draft: FaultIsolationDraft) {
  const remainingNested = draft.isolationSteps.some((step) => step.reviewIssues.length || hasLinkReviews(step.answer))
  draft.status = draft.reviewIssues.length || remainingNested || draft.unmappedItems.length ? 'REVIEW_REQUIRED' : 'READY'
}

function eachLink(answer: FaultIsolationDraft['isolationSteps'][number]['answer'], visit: (link: FaultAnswerLinkDraft, branchIndex: number) => void) {
  if (!answer) return
  if (answer.type === 'YES_NO') { if (answer.yesAnswer) visit(answer.yesAnswer, 0); if (answer.noAnswer) visit(answer.noAnswer, 1); return }
  answer.choices.forEach(visit)
}
function hasLinkReviews(answer: FaultIsolationDraft['isolationSteps'][number]['answer']) {
  let found = false; eachLink(answer, (link) => { found ||= link.reviewIssues.length > 0 }); return found
}
function isTaskUnmappedItem(task: ReviewTask, item: FaultUnmappedItem) {
  if (item.sourceSemanticStepId !== task.sourceSemanticStepId) return false
  if (task.issues.some((issue) => issue.code === 'ACTION_ONLY_STEP_REQUIRES_REVIEW') && item.type === 'ACTION_ONLY_STEP') return true
  if (task.issues.some((issue) => issue.code === 'UNMAPPED_BRANCH_ADDITIONAL_ACTION')) {
    return Boolean(item.text && task.relatedTexts.includes(item.text))
  }
  if (!task.issues.some((issue) => issue.code === 'YES_NO_ROLE_AMBIGUOUS') || item.type !== 'YES_NO_BRANCH_ROLE_UNMAPPED') return false
  const taskRefs = new Set(task.sourceRefs.map((ref) => `${ref.cellId}|${ref.sourceText}`))
  return item.sourceRefs.some((ref) => taskRefs.has(`${ref.cellId}|${ref.sourceText}`))
}
