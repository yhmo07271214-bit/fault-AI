import type { EditorValidationResult } from './faultEditorValidation'
import type { FaultAnswerLinkDraft, FaultIsolationDraft, IsolationStepDraft } from '../types/fault'
import type { ReviewTask } from '../review/reviewTaskAggregator'
import { getReviewResolutionPolicy } from './reviewResolutionPolicy'

export interface ReviewCompletionCheck { satisfied: boolean; reason?: string }

export function checkReviewTaskCompletion(task: ReviewTask, draft: FaultIsolationDraft, originalDraft: FaultIsolationDraft | null, editorValidation: EditorValidationResult): ReviewCompletionCheck {
  const policy = getReviewResolutionPolicy(task)
  if (policy.mode === 'HUMAN_CONFIRMABLE') return { satisfied: true }
  if (policy.mode === 'BLOCKED') return { satisfied: false, reason: policy.label }
  for (const issue of task.issues) {
    if (issue.code === 'TARGET_UNRESOLVED' || issue.code === 'TARGET_STEP_UNRESOLVED') {
      const link = taskBranchLink(task, draft); if (!link?.targetRefId || link.targetType === 'UNRESOLVED') return { satisfied: false, reason: '分支目标仍未连接。' }
    } else if (issue.code === 'CHOICE_TEXT_MISSING') {
      const link = taskBranchLink(task, draft); if (!link?.sourceCondition?.trim()) return { satisfied: false, reason: 'Choice 文本仍未填写。' }
    } else if (issue.code === 'TOPOLOGY_CYCLE' || issue.code === 'TOPOLOGY_CYCLE_NOT_SUPPORTED') {
      if (hasBusinessCycle(draft)) return { satisfied: false, reason: '当前仍存在不支持的业务循环。' }
    } else if (issue.code === 'QUESTION_MISSING') {
      const step = taskStep(task, draft); if (!step?.question?.text?.trim()) return { satisfied: false, reason: '判断内容仍未填写。' }
    } else if (issue.code === 'YES_NO_ROLE_AMBIGUOUS') {
      const step = taskStep(task, draft); if (step?.answer?.type !== 'YES_NO' || !step.answer.yesAnswer || !step.answer.noAnswer) return { satisfied: false, reason: '请配置完整的 Yes / No 分支。' }
    } else if (issue.code === 'UNMAPPED_BRANCH_ADDITIONAL_ACTION' || issue.code === 'ACTION_ONLY_STEP_REQUIRES_REVIEW') {
      if (!hasRelevantBusinessChange(task, draft, originalDraft)) return { satisfied: false, reason: '请先校正与该复核项相关的流程内容。' }
      if (!editorValidation.validForXml) return { satisfied: false, reason: '相关校正后仍存在待完善的流程结构。' }
    }
  }
  return { satisfied: true }
}

export function hasRelevantBusinessChange(task: ReviewTask, draft: FaultIsolationDraft, originalDraft: FaultIsolationDraft | null) {
  if (!originalDraft || !task.sourceSemanticStepId) return false
  const current = taskStep(task, draft); const original = taskStep(task, originalDraft)
  if (!current || !original) return current !== original
  if (task.targetType !== 'BRANCH') return stable(current) !== stable(original)
  return stable(taskBranchLink(task, draft)) !== stable(taskBranchLink(task, originalDraft))
}

function taskStep(task: ReviewTask, draft: FaultIsolationDraft) { return draft.isolationSteps.find((step) => step.sourceSemanticStepId === task.sourceSemanticStepId) }
function taskBranchLink(task: ReviewTask, draft: FaultIsolationDraft): FaultAnswerLinkDraft | null {
  const step = taskStep(task, draft); const index = Number(task.targetBranchKey)
  if (!step || !Number.isInteger(index) || index < 0 || !step.answer) return null
  return step.answer.type === 'YES_NO' ? (index === 0 ? step.answer.yesAnswer : index === 1 ? step.answer.noAnswer : null) : step.answer.choices[index] ?? null
}
function stable(value: unknown) { return JSON.stringify(value ?? null) }
function hasBusinessCycle(draft: FaultIsolationDraft) {
  const outgoing = new Map<string, string[]>()
  for (const step of draft.isolationSteps) {
    const links = step.answer?.type === 'YES_NO' ? [step.answer.yesAnswer, step.answer.noAnswer] : step.answer?.choices ?? []
    outgoing.set(step.id, links.filter((link): link is FaultAnswerLinkDraft => Boolean(link?.targetRefId && link.targetType === 'STEP')).map((link) => link.targetRefId!))
  }
  const visiting = new Set<string>(); const visited = new Set<string>()
  const visit = (id: string): boolean => {
    if (visiting.has(id)) return true
    if (visited.has(id)) return false
    visiting.add(id); const found = (outgoing.get(id) ?? []).some(visit); visiting.delete(id); visited.add(id); return found
  }
  return [...outgoing.keys()].some(visit)
}
