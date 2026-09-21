import type { FaultIsolationDraft } from '../types/fault'
import { toRaw } from 'vue'

export interface FaultEditorIdentityState {
  stepActionIds: Record<string, string[]>
  stepQuestionIds: Record<string, string>
  questionBranchIds: Record<string, string[]>
  nextSequence: number
  nextManualStepSequence: number
  nextManualEndSequence: number
}

export interface FaultEditorPlacementState {
  /** Initial drop positions for newly-created nodes. Ordinary node dragging stays view state. */
  initialNodePositions: Record<string, { x: number; y: number }>
}

export function createFaultEditorIdentityState(draft: FaultIsolationDraft): FaultEditorIdentityState {
  let sequence = 1
  const next = (prefix: 'EA' | 'EQ' | 'EB') => `${prefix}-${String(sequence++).padStart(6, '0')}`
  const questionEntries = draft.isolationSteps.filter((step) => step.question).map((step) => [step.id, next('EQ')] as const)
  const questionIds = Object.fromEntries(questionEntries)
  return {
    stepActionIds: Object.fromEntries(draft.isolationSteps.map((step) => [step.id, step.actions.map(() => next('EA'))])),
    stepQuestionIds: questionIds,
    questionBranchIds: Object.fromEntries(draft.isolationSteps.filter((step) => step.question && step.answer).map((step) => {
      const questionId = questionIds[step.id]
      const count = step.answer!.type === 'YES_NO' ? 2 : step.answer!.choices.length
      return [questionId, Array.from({ length: count }, () => next('EB'))]
    })),
    nextSequence: sequence,
    nextManualStepSequence: 1,
    nextManualEndSequence: 1,
  }
}

export function createFaultEditorPlacementState(): FaultEditorPlacementState {
  return { initialNodePositions: {} }
}

export function cloneFaultEditorIdentityState(state: FaultEditorIdentityState): FaultEditorIdentityState {
  return structuredClone(toRaw(state))
}

export function cloneFaultEditorPlacementState(state: FaultEditorPlacementState): FaultEditorPlacementState {
  return structuredClone(toRaw(state))
}

export function allocateEditorId(state: FaultEditorIdentityState, kind: 'action' | 'question' | 'branch') {
  const prefix = kind === 'action' ? 'EA' : kind === 'question' ? 'EQ' : 'EB'
  return `${prefix}-${String(state.nextSequence++).padStart(6, '0')}`
}

export function allocateManualBusinessId(state: FaultEditorIdentityState, kind: 'step' | 'end') {
  if (kind === 'step') return `FSTEP-MANUAL-${String(state.nextManualStepSequence++).padStart(4, '0')}`
  return `FEND-MANUAL-${String(state.nextManualEndSequence++).padStart(4, '0')}`
}
