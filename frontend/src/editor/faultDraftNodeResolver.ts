import type { FaultActionDraft, FaultIsolationDraft, FaultQuestionDraft, IsolationProcedureEndDraft, IsolationStepDraft } from '../types/fault'

export type ResolvedFaultDraftNode =
  | { kind: 'action'; nodeId: string; step: IsolationStepDraft; action: FaultActionDraft; actionIndex: number }
  | { kind: 'question'; nodeId: string; step: IsolationStepDraft; question: FaultQuestionDraft | null }
  | { kind: 'end'; nodeId: string; end: IsolationProcedureEndDraft }

export type FaultNodeEditCommand =
  | { kind: 'action'; nodeId: string; text: string }
  | { kind: 'question'; nodeId: string; text: string }
  | { kind: 'end'; nodeId: string; heading: string; actionTexts: string[] }

export function resolveFaultDraftNode(draft: FaultIsolationDraft, nodeId: string): ResolvedFaultDraftNode | null {
  if (nodeId.startsWith('ACT::')) {
    const match = /^ACT::(.+)::(\d+)$/.exec(nodeId)
    if (!match) return null
    const step = draft.isolationSteps.find((item) => item.id === match[1]); const actionIndex = Number(match[2])
    const action = step?.actions[actionIndex]
    return step && action ? { kind: 'action', nodeId, step, action, actionIndex } : null
  }
  if (nodeId.startsWith('Q::')) {
    const step = draft.isolationSteps.find((item) => item.id === nodeId.slice('Q::'.length))
    return step ? { kind: 'question', nodeId, step, question: step.question } : null
  }
  if (nodeId.startsWith('END::')) {
    const end = draft.procedureEnds.find((item) => item.id === nodeId.slice('END::'.length))
    return end ? { kind: 'end', nodeId, end } : null
  }
  return null
}

export function applyFaultNodeEdit(draft: FaultIsolationDraft, command: FaultNodeEditCommand) {
  const resolved = resolveFaultDraftNode(draft, command.nodeId)
  if (!resolved) return false
  if (command.kind === 'action' && resolved.kind === 'action') { resolved.action.text = command.text; return true }
  if (command.kind === 'question' && resolved.kind === 'question') {
    if (!resolved.question) return false
    resolved.question.text = command.text.trim() ? command.text : null
    return true
  }
  if (command.kind !== 'end' || resolved.kind !== 'end') return false
  resolved.end.heading = command.heading
  resolved.end.actions.forEach((action, index) => { action.text = command.actionTexts[index] ?? action.text })
  return true
}

export function isFaultDraftNodeModified(nodeId: string, workingDraft: FaultIsolationDraft, originalDraft: FaultIsolationDraft | null) {
  if (!originalDraft) return false
  const current = resolveFaultDraftNode(workingDraft, nodeId); const original = resolveFaultDraftNode(originalDraft, nodeId)
  if (!current || !original || current.kind !== original.kind) return Boolean(current || original)
  if (current.kind === 'action' && original.kind === 'action') return current.action.text !== original.action.text
  if (current.kind === 'question' && original.kind === 'question') return current.question?.text !== original.question?.text
  if (current.kind === 'end' && original.kind === 'end') {
    return current.end.heading !== original.end.heading || current.end.actions.some((action, index) => action.text !== original.end.actions[index]?.text)
  }
  return false
}
