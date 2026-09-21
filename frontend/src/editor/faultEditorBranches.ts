import type { FaultAnswerDraft, FaultAnswerLinkDraft, FaultIsolationDraft } from '../types/fault'
import { allocateEditorId, type FaultEditorIdentityState } from './faultEditorIdentity'

export type EditorAnswerType = 'YES_NO' | 'CHOICES'
export interface BranchTarget { nodeId: string; kind: 'action' | 'question' | 'end'; stepId: string | null; endId: string | null; isStepEntry: boolean }
export interface BranchCommandResult { error?: string }

export function setQuestionAnswerType(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, questionEditorId: string, type: EditorAnswerType): BranchCommandResult {
  const step = questionStep(draft, identities, questionEditorId); if (!step?.question) return { error: '当前 Question 已不存在。' }
  if (step.answer?.type === type) return {}
  const count = type === 'YES_NO' ? 2 : 0
  identities.questionBranchIds[questionEditorId] = Array.from({ length: count }, () => allocateEditorId(identities, 'branch'))
  step.answer = type === 'YES_NO'
    ? { type, yesAnswer: emptyLink(), noAnswer: emptyLink(), choices: [] }
    : { type, yesAnswer: null, noAnswer: null, choices: [] }
  return {}
}

export function addChoice(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, questionEditorId: string): BranchCommandResult {
  const step = questionStep(draft, identities, questionEditorId); if (!step?.answer || step.answer.type !== 'CHOICES') return { error: '请先配置 Choice 回答类型。' }
  step.answer.choices.push({ ...emptyLink(), sourceCondition: '' }); (identities.questionBranchIds[questionEditorId] ??= []).push(allocateEditorId(identities, 'branch')); return {}
}
export function updateChoiceText(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, branchId: string, text: string): BranchCommandResult {
  const resolved = resolveBranch(draft, identities, branchId); if (!resolved || resolved.answer.type !== 'CHOICES') return { error: '当前 Choice 已不存在。' }
  resolved.link.sourceCondition = text; return {}
}
export function removeChoice(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, branchId: string): BranchCommandResult {
  const resolved = resolveBranch(draft, identities, branchId); if (!resolved || resolved.answer.type !== 'CHOICES') return { error: '当前 Choice 已不存在。' }
  resolved.answer.choices.splice(resolved.index, 1); identities.questionBranchIds[resolved.questionEditorId].splice(resolved.index, 1); return {}
}
export function connectBranch(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, branchId: string, target: BranchTarget): BranchCommandResult {
  const resolved = resolveBranch(draft, identities, branchId); if (!resolved) return { error: '当前分支已不存在。' }
  if (target.kind !== 'end' && (!target.stepId || !target.isStepEntry)) return { error: '请选择该流程段的首节点作为分支目标。' }
  if (target.kind !== 'end' && wouldCreateCycle(draft, resolved.step.id, target.stepId!)) return { error: '该连接会形成循环路径，当前故障流程不支持循环。' }
  resolved.link.targetType = target.kind === 'end' ? 'END' : 'STEP'; resolved.link.targetRefId = target.kind === 'end' ? target.endId : target.stepId; resolved.link.candidateStepIds = []
  return {}
}
export function disconnectBranch(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, branchId: string): BranchCommandResult {
  const resolved = resolveBranch(draft, identities, branchId); if (!resolved) return { error: '当前分支已不存在。' }
  resolved.link.targetRefId = null; resolved.link.targetType = 'STEP'; resolved.link.candidateStepIds = []; return {}
}

/** Converts the internal branch target reference into the label shown to editors. */
export function resolveBranchTargetDisplay(draft: FaultIsolationDraft, link: FaultAnswerLinkDraft): string {
  if (link.targetType === 'UNRESOLVED') return '后续目标待确认'
  if (!link.targetRefId) return '未连接'
  if (link.targetType === 'END') {
    const end = draft.procedureEnds.find((item) => item.id === link.targetRefId)
    if (!end) return 'End · 目标待确认'
    return `End · ${end.actions.map((action) => action.text).find(Boolean) || end.heading || '未填写 End'}`
  }
  const step = draft.isolationSteps.find((item) => item.id === link.targetRefId)
  if (!step) return '目标待确认'
  const action = step.actions[0]
  if (action) return `Action · ${action.text || '未填写 Action'}`
  if (step.question) return `Question · ${step.question.text || '未填写 Question'}`
  return '目标待确认'
}

export function resolveBranch(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, branchId: string) {
  for (const step of draft.isolationSteps) {
    const questionEditorId = identities.stepQuestionIds[step.id]; const answer = step.answer
    if (!questionEditorId || !answer) continue
    const index = identities.questionBranchIds[questionEditorId]?.indexOf(branchId) ?? -1
    if (index < 0) continue
    const link = answer.type === 'YES_NO' ? (index === 0 ? answer.yesAnswer : answer.noAnswer) : answer.choices[index]
    if (link) return { step, answer, link, index, questionEditorId, branchId }
  }
  return null
}

function questionStep(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, questionEditorId: string) { return draft.isolationSteps.find((step) => identities.stepQuestionIds[step.id] === questionEditorId) }
function emptyLink(): FaultAnswerLinkDraft { return { sourceCondition: null, targetRefId: null, targetType: 'STEP', candidateStepIds: [], reviewStatus: 'READY', reviewIssues: [], sourceRefs: [] } }
function wouldCreateCycle(draft: FaultIsolationDraft, sourceStepId: string, targetStepId: string) {
  if (sourceStepId === targetStepId) return true
  const outgoing = new Map<string, string[]>()
  for (const step of draft.isolationSteps) {
    const links = step.answer?.type === 'YES_NO' ? [step.answer.yesAnswer, step.answer.noAnswer] : step.answer?.choices ?? []
    outgoing.set(step.id, links.filter((link): link is FaultAnswerLinkDraft => link !== null).filter((link) => link.targetType === 'STEP' && Boolean(link.targetRefId)).map((link) => link.targetRefId!))
  }
  const pending = [targetStepId]; const visited = new Set<string>()
  while (pending.length) { const current = pending.pop()!; if (current === sourceStepId) return true; if (visited.has(current)) continue; visited.add(current); pending.push(...(outgoing.get(current) ?? [])) }
  return false
}
