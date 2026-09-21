import type { Evidence, FaultAnswerLinkDraft, FaultDraftReviewIssue, FaultIsolationDraft } from '../types/fault'

export type ReviewTaskTargetType = 'STEP' | 'BRANCH' | 'GLOBAL'
export type ReviewTaskStatus = 'PENDING' | 'RESOLVED'

export interface ReviewTask {
  id: string
  /** Stable grouping identity shared by aggregation and resolution. */
  groupKey: string
  targetType: ReviewTaskTargetType
  targetStepId: string | null
  sourceSemanticStepId: string | null
  targetBranchKey?: string
  title: string
  summary: string
  issues: FaultDraftReviewIssue[]
  /** Located raw issue keys; do not resolve by a transient UI array index. */
  rawIssueKeys: string[]
  sourceRefs: Evidence[]
  status: ReviewTaskStatus
  relatedTexts: string[]
}

export const BRANCH_REVIEW_CODES = new Set([
  'BRANCH_CONDITION_AMBIGUOUS', 'BRANCH_CONDITION_MISSING', 'CHOICE_TEXT_MISSING',
  'TARGET_UNRESOLVED', 'TARGET_STEP_UNRESOLVED', 'YES_NO_ROLE_AMBIGUOUS',
  'UNMAPPED_BRANCH_ADDITIONAL_ACTION',
])
export const STEP_REVIEW_CODES = new Set(['QUESTION_MISSING', 'ACTION_ONLY_STEP_REQUIRES_REVIEW'])

interface LocatedIssue { issue: FaultDraftReviewIssue; sourceSemanticStepId: string | null; targetStepId: string | null; branchIndex: number | null }

/** Stable raw business identity; locations supplied by the owner fill legacy null fields. */
export function reviewTaskRawIssueKey(issue: FaultDraftReviewIssue, sourceSemanticStepId = issue.sourceSemanticStepId, branchIndex = issue.branchIndex) {
  return [issue.code, sourceSemanticStepId ?? '', branchIndex ?? '', issue.relatedText ?? ''].join('|')
}

/** The one grouping rule used by both the navigator and review resolution. */
export function getReviewGroupKey(issue: FaultDraftReviewIssue, sourceSemanticStepId = issue.sourceSemanticStepId, branchIndex = issue.branchIndex) {
  if (BRANCH_REVIEW_CODES.has(issue.code) && sourceSemanticStepId && branchIndex !== null) return `BRANCH|${sourceSemanticStepId}|${branchIndex}`
  if (STEP_REVIEW_CODES.has(issue.code) && sourceSemanticStepId) return `STEP|${sourceSemanticStepId}`
  return `GLOBAL|${issue.code}|${sourceSemanticStepId ?? ''}|${branchIndex ?? ''}|${issue.relatedText ?? ''}`
}

/** Groups diagnostics into business actions while retaining unknown codes as conservative global tasks. */
export function aggregateReviewTasks(draft: FaultIsolationDraft): ReviewTask[] {
  const locations = collectLocatedIssues(draft)
  const branchLocations = locations.filter((item) => item.branchIndex !== null && item.sourceSemanticStepId)
  const normalized = new Map<string, LocatedIssue>()
  for (const item of locations) {
    const located = resolveLocation(item, branchLocations)
    const key = reviewTaskRawIssueKey(located.issue, located.sourceSemanticStepId, located.branchIndex)
    const existing = normalized.get(key)
    if (!existing || (!existing.targetStepId && located.targetStepId)) normalized.set(key, located)
  }
  const groups = new Map<string, LocatedIssue[]>()
  for (const item of normalized.values()) addToGroup(groups, getReviewGroupKey(item.issue, item.sourceSemanticStepId, item.branchIndex), item)
  return [...groups.entries()].sort(([left], [right]) => left.localeCompare(right)).map(([key, items]) => buildTask(key, items))
}

function collectLocatedIssues(draft: FaultIsolationDraft) {
  const items: LocatedIssue[] = draft.reviewIssues.map((issue) => ({ issue, sourceSemanticStepId: issue.sourceSemanticStepId, targetStepId: null, branchIndex: issue.branchIndex }))
  for (const step of draft.isolationSteps) {
    const stepLocation = { sourceSemanticStepId: step.sourceSemanticStepId, targetStepId: step.id }
    step.reviewIssues.forEach((issue) => items.push({ issue, ...stepLocation, sourceSemanticStepId: issue.sourceSemanticStepId ?? stepLocation.sourceSemanticStepId, branchIndex: issue.branchIndex }))
    eachAnswerLink(step.answer, (link, branchIndex) => link.reviewIssues.forEach((issue) => items.push({ issue, ...stepLocation, sourceSemanticStepId: issue.sourceSemanticStepId ?? stepLocation.sourceSemanticStepId, branchIndex: issue.branchIndex ?? branchIndex })))
  }
  return items
}

function eachAnswerLink(answer: FaultIsolationDraft['isolationSteps'][number]['answer'], visit: (link: FaultAnswerLinkDraft, branchIndex: number) => void) {
  if (!answer) return
  if (answer.type === 'YES_NO') { if (answer.yesAnswer) visit(answer.yesAnswer, 0); if (answer.noAnswer) visit(answer.noAnswer, 1); return }
  answer.choices.forEach(visit)
}
function resolveLocation(item: LocatedIssue, branchLocations: LocatedIssue[]) {
  if (item.sourceSemanticStepId && item.branchIndex !== null) return item
  const candidates = branchLocations.filter((candidate) => candidate.issue.code === item.issue.code && candidate.issue.message === item.issue.message && candidate.issue.relatedText === item.issue.relatedText)
  return candidates.length === 1 ? candidates[0] : item
}
function addToGroup(groups: Map<string, LocatedIssue[]>, key: string, item: LocatedIssue) { groups.set(key, [...(groups.get(key) ?? []), item]) }

function buildTask(groupKey: string, items: LocatedIssue[]): ReviewTask {
  const [targetType, sourceSemanticStepId, branchKey] = groupKey.split('|')
  const issues = items.map((item) => item.issue).sort((left, right) => left.code.localeCompare(right.code))
  const relatedTexts = [...new Set(issues.map((issue) => issue.relatedText).filter((text): text is string => Boolean(text)))]
  const sourceRefs = uniqueRefs(issues.flatMap((issue) => issue.sourceRefs))
  const rawIssueKeys = items.map((item) => reviewTaskRawIssueKey(item.issue, item.sourceSemanticStepId, item.branchIndex))
  const targetStepId = items.find((item) => item.targetStepId)?.targetStepId ?? null
  if (targetType === 'BRANCH') return { id: `REVIEW::${groupKey}`, groupKey, targetType: 'BRANCH', targetStepId, sourceSemanticStepId: sourceSemanticStepId || null, targetBranchKey: branchKey, title: '该分支需要确认', summary: branchSummary(issues, relatedTexts), issues, rawIssueKeys, sourceRefs, relatedTexts, status: 'PENDING' }
  if (targetType === 'STEP') return { id: `REVIEW::${groupKey}`, groupKey, targetType: 'STEP', targetStepId, sourceSemanticStepId: sourceSemanticStepId || null, title: '该步骤需要确认', summary: stepSummary(issues), issues, rawIssueKeys, sourceRefs, relatedTexts, status: 'PENDING' }
  return { id: `REVIEW::${groupKey}`, groupKey, targetType: 'GLOBAL', targetStepId, sourceSemanticStepId: sourceSemanticStepId || null, title: '该流程需要确认', summary: issues.map((issue) => issue.message).filter(Boolean).join('；') || '该流程需要人工确认', issues, rawIssueKeys, sourceRefs, relatedTexts, status: 'PENDING' }
}
function branchSummary(issues: FaultDraftReviewIssue[], relatedTexts: string[]) {
  const summaries: string[] = []
  if (issues.some((issue) => issue.code === 'BRANCH_CONDITION_AMBIGUOUS' || issue.code === 'BRANCH_CONDITION_MISSING' || issue.code === 'CHOICE_TEXT_MISSING')) summaries.push('分支条件未明确')
  if (issues.some((issue) => issue.code === 'TARGET_UNRESOLVED' || issue.code === 'TARGET_STEP_UNRESOLVED')) summaries.push('后续目标待确认')
  if (issues.some((issue) => issue.code === 'YES_NO_ROLE_AMBIGUOUS')) summaries.push('分支角色需确认')
  relatedTexts.forEach((text) => summaries.push(`检测到附加动作“${text}”`))
  return summaries.join('；') || '该分支需要人工确认'
}
function stepSummary(issues: FaultDraftReviewIssue[]) {
  const summaries: string[] = []
  if (issues.some((issue) => issue.code === 'QUESTION_MISSING')) summaries.push('缺少判断内容')
  if (issues.some((issue) => issue.code === 'ACTION_ONLY_STEP_REQUIRES_REVIEW')) summaries.push('步骤缺少可执行动作')
  return summaries.join('；') || '该步骤需要人工确认'
}
function uniqueRefs(refs: Evidence[]) { const result = new Map<string, Evidence>(); refs.forEach((ref) => result.set(`${ref.cellId}|${ref.sourceText}`, ref)); return [...result.values()] }
