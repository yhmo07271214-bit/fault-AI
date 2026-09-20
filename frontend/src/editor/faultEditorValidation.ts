import type { FaultIsolationDraft } from '../types/fault'

export interface EditorValidationIssue { code: 'INCOMPLETE_QUESTION_ANSWER' | 'BROKEN_REFERENCE' | 'EMPTY_REFERENCED_INTERNAL_STEP'; message: string }
export interface EditorValidationResult { validForXml: boolean; issues: EditorValidationIssue[] }

/** Editor-only gates: they never mutate AI review issues or Draft status. */
export function validateFaultEditorDraft(draft: FaultIsolationDraft): EditorValidationResult {
  const issues: EditorValidationIssue[] = []
  const stepIds = new Set(draft.isolationSteps.map((step) => step.id))
  const endIds = new Set(draft.procedureEnds.map((end) => end.id))
  const referencedStepIds = new Set<string>()
  for (const step of draft.isolationSteps) {
    if (step.question && !step.answer) issues.push({ code: 'INCOMPLETE_QUESTION_ANSWER', message: `Step ${step.id} 的 Question 尚未配置回答分支。` })
    const links = step.answer?.type === 'YES_NO' ? [step.answer.yesAnswer, step.answer.noAnswer] : step.answer?.choices ?? []
    for (const link of links) {
      if (!link || link.targetType === 'UNRESOLVED') continue
      if (link.targetType === 'STEP' && link.targetRefId) referencedStepIds.add(link.targetRefId)
      const exists = link.targetType === 'STEP' ? stepIds.has(link.targetRefId ?? '') : endIds.has(link.targetRefId ?? '')
      if (!exists) issues.push({ code: 'BROKEN_REFERENCE', message: `Step ${step.id} 存在指向已不存在目标的分支。` })
    }
  }
  for (const step of draft.isolationSteps) {
    if (step.actions.length === 0 && !step.question && !step.answer && (step.id === draft.entryStepId || referencedStepIds.has(step.id))) {
      issues.push({ code: 'EMPTY_REFERENCED_INTERNAL_STEP', message: `Step ${step.id} 没有可显示组件，但仍被入口或分支引用。` })
    }
  }
  return { validForXml: issues.length === 0, issues }
}
