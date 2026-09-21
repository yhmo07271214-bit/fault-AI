import type { FaultActionDraft, FaultIsolationDraft, FaultQuestionDraft, IsolationProcedureEndDraft, IsolationStepDraft } from '../types/fault'
import { allocateEditorId, allocateManualBusinessId, type FaultEditorIdentityState, type FaultEditorPlacementState } from './faultEditorIdentity'

export type FaultComponentKind = 'action' | 'question' | 'end'
export interface FaultComponentDrop { kind: FaultComponentKind; point: { x: number; y: number }; stepId?: string; actionIndex?: number; insertAfter?: boolean }
export interface FaultStructureResult { nodeId?: string; error?: string }

export function addFaultComponent(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, placements: FaultEditorPlacementState, drop: FaultComponentDrop): FaultStructureResult {
  if (drop.kind === 'end') {
    const id = allocateManualBusinessId(identities, 'end'); const nodeId = `END::${id}`
    draft.procedureEnds.push({ id, sourceSemanticStepId: id, sourceBranchIndex: null, heading: '', actions: [], sourceRefs: [] })
    placements.initialNodePositions[nodeId] = drop.point; return { nodeId }
  }
  const target = drop.stepId ? draft.isolationSteps.find((step) => step.id === drop.stepId) : undefined
  if (drop.kind === 'action') {
    const step = target ?? createManualStep(draft, identities)
    const ids = identities.stepActionIds[step.id] ?? (identities.stepActionIds[step.id] = [])
    const index = target && drop.actionIndex !== undefined ? drop.actionIndex + (drop.insertAfter ? 1 : 0) : step.actions.length
    const editorId = allocateEditorId(identities, 'action')
    step.actions.splice(index, 0, emptyAction()); ids.splice(index, 0, editorId)
    const nodeId = `ACT::${editorId}`; if (!target) placements.initialNodePositions[nodeId] = drop.point
    return { nodeId }
  }
  const step = target ?? createManualStep(draft, identities)
  if (step.question) return { error: '一个 isolationStep 只能包含一个 Question。' }
  const editorId = allocateEditorId(identities, 'question')
    step.question = emptyQuestion(); step.answer = null; identities.stepQuestionIds[step.id] = editorId; identities.questionBranchIds[editorId] = []
  const nodeId = `Q::${editorId}`; if (!target) placements.initialNodePositions[nodeId] = drop.point
  return { nodeId }
}

export function deleteFaultComponent(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, placements: FaultEditorPlacementState, nodeId: string): FaultStructureResult {
  if (nodeId.startsWith('ACT::')) {
    const editorId = nodeId.slice(5); const step = draft.isolationSteps.find((item) => identities.stepActionIds[item.id]?.includes(editorId)); if (!step) return { error: '当前 Action 已不存在。' }
    const index = identities.stepActionIds[step.id].indexOf(editorId); step.actions.splice(index, 1); identities.stepActionIds[step.id].splice(index, 1); delete placements.initialNodePositions[nodeId]
    cleanupInternalEmptySteps(draft, identities, placements); return {}
  }
  if (nodeId.startsWith('Q::')) {
    const editorId = nodeId.slice(3); const step = draft.isolationSteps.find((item) => identities.stepQuestionIds[item.id] === editorId); if (!step || !step.question) return { error: '当前 Question 已不存在。' }
    step.question = null; step.answer = null; delete identities.questionBranchIds[editorId]; delete identities.stepQuestionIds[step.id]; delete placements.initialNodePositions[nodeId]
    cleanupInternalEmptySteps(draft, identities, placements); return {}
  }
  if (nodeId.startsWith('END::')) {
    const endId = nodeId.slice(5); const referenced = draft.isolationSteps.some((step) => answerLinks(step).some((link) => link.targetType === 'END' && link.targetRefId === endId))
    if (referenced) return { error: '该 End 仍被故障分支引用，请先删除或调整相关连接。' }
    const index = draft.procedureEnds.findIndex((end) => end.id === endId); if (index < 0) return { error: '当前 End 已不存在。' }
    draft.procedureEnds.splice(index, 1); delete placements.initialNodePositions[nodeId]; return {}
  }
  return { error: '当前组件不可删除。' }
}

/** Removes non-business backing Steps before Vue can project them into the graph. */
export function cleanupInternalEmptySteps(draft: FaultIsolationDraft, identities: FaultEditorIdentityState, placements: FaultEditorPlacementState) {
  const referencedStepIds = new Set(draft.isolationSteps.flatMap((step) => answerLinks(step)
    .filter((link) => link.targetType === 'STEP' && link.targetRefId).map((link) => link.targetRefId!)))
  const removable = draft.isolationSteps.filter((step) => step.actions.length === 0 && !step.question && !step.answer && step.id !== draft.entryStepId && !referencedStepIds.has(step.id))
  if (!removable.length) return
  const removedIds = new Set(removable.map((step) => step.id))
  removable.forEach((step) => {
    for (const actionId of identities.stepActionIds[step.id] ?? []) delete placements.initialNodePositions[`ACT::${actionId}`]
    const questionId = identities.stepQuestionIds[step.id]; if (questionId) delete placements.initialNodePositions[`Q::${questionId}`]
    delete identities.stepActionIds[step.id]; if (questionId) delete identities.questionBranchIds[questionId]; delete identities.stepQuestionIds[step.id]
  })
  draft.isolationSteps = draft.isolationSteps.filter((step) => !removedIds.has(step.id))
}

function createManualStep(draft: FaultIsolationDraft, identities: FaultEditorIdentityState): IsolationStepDraft {
  const id = allocateManualBusinessId(identities, 'step')
  const step: IsolationStepDraft = { id, sourceSemanticStepId: id, actions: [], question: null, answer: null, reviewStatus: 'READY', reviewIssues: [], sourceRefs: [] }
  draft.isolationSteps.push(step); identities.stepActionIds[id] = []; return step
}
function emptyAction(): FaultActionDraft { return { text: '', sourceRefs: [] } }
function emptyQuestion(): FaultQuestionDraft { return { text: null, sourceType: 'MISSING', sourceRefs: [] } }
function answerLinks(step: IsolationStepDraft) {
  if (!step.answer) return []
  return step.answer.type === 'YES_NO' ? [step.answer.yesAnswer, step.answer.noAnswer].filter((link): link is NonNullable<typeof link> => Boolean(link)) : step.answer.choices
}
