import { computed, ref } from 'vue'
import type { FaultIsolationDraft } from '../types/fault'
import { cloneFaultIsolationDraft } from './faultDraftClone'
import { isSameFaultDraft } from './faultDraftCompare'
import { cloneFaultEditorIdentityState, cloneFaultEditorPlacementState, createFaultEditorIdentityState, createFaultEditorPlacementState, type FaultEditorIdentityState, type FaultEditorPlacementState } from './faultEditorIdentity'
import { cleanupInternalEmptySteps } from './faultEditorStructure'

export interface FaultEditorSnapshot { draft: FaultIsolationDraft; identities: FaultEditorIdentityState; placements: FaultEditorPlacementState }
export interface FaultDraftHistoryEntry { label: string; snapshot: FaultEditorSnapshot }
const HISTORY_LIMIT = 50

/** Business edits snapshot their front-end identity sidecar; viewport dragging stays outside history. */
export function useFaultEditorSession() {
  const originalDraft = ref<FaultIsolationDraft | null>(null)
  const workingDraft = ref<FaultIsolationDraft | null>(null)
  const identities = ref<FaultEditorIdentityState>(createFaultEditorIdentityState(emptyDraft()))
  const placements = ref<FaultEditorPlacementState>(createFaultEditorPlacementState())
  const originalIdentities = ref<FaultEditorIdentityState>(createFaultEditorIdentityState(emptyDraft()))
  const originalPlacements = ref<FaultEditorPlacementState>(createFaultEditorPlacementState())
  const past = ref<FaultDraftHistoryEntry[]>([])
  const future = ref<FaultDraftHistoryEntry[]>([])
  const isEditing = ref(false)
  const sessionKey = ref(0)
  const businessRevision = ref(0)
  const dirty = computed(() => Boolean(originalDraft.value && workingDraft.value && !isSameFaultDraft(originalDraft.value, workingDraft.value)))
  const canUndo = computed(() => past.value.length > 0)
  const canRedo = computed(() => future.value.length > 0)

  function startSession(draft: FaultIsolationDraft) {
    const normalized = cloneFaultIsolationDraft(draft)
    identities.value = createFaultEditorIdentityState(normalized); placements.value = createFaultEditorPlacementState()
    cleanupInternalEmptySteps(normalized, identities.value, placements.value)
    originalDraft.value = cloneFaultIsolationDraft(normalized); workingDraft.value = cloneFaultIsolationDraft(normalized)
    originalIdentities.value = cloneFaultEditorIdentityState(identities.value); originalPlacements.value = cloneFaultEditorPlacementState(placements.value)
    past.value = []; future.value = []; isEditing.value = false; sessionKey.value += 1
  }
  function clearSession() {
    originalDraft.value = null; workingDraft.value = null; identities.value = createFaultEditorIdentityState(emptyDraft()); placements.value = createFaultEditorPlacementState()
    originalIdentities.value = createFaultEditorIdentityState(emptyDraft()); originalPlacements.value = createFaultEditorPlacementState()
    past.value = []; future.value = []; isEditing.value = false; sessionKey.value += 1
  }
  function enterEdit() { if (workingDraft.value) isEditing.value = true }
  function exitEdit() { isEditing.value = false }
  function applyDraftChange(label: string, updater: (draft: FaultIsolationDraft) => void) { return applySnapshotChange(label, (next) => updater(next.draft)) }
  function applyStructureChange(label: string, updater: (snapshot: FaultEditorSnapshot) => void) { return applySnapshotChange(label, updater) }
  function replaceWorkingDraft(label: string, next: FaultIsolationDraft) { return applySnapshotChange(label, (snapshot) => { snapshot.draft = cloneFaultIsolationDraft(next) }) }
  function applySnapshotChange(label: string, updater: (snapshot: FaultEditorSnapshot) => void) {
    if (!workingDraft.value) return false
    const current = captureSnapshot(); const next = cloneSnapshot(current); updater(next)
    if (isSameFaultDraft(current.draft, next.draft)) return false
    pushPast(label, current); restoreSnapshot(next); future.value = []; businessRevision.value += 1
    return true
  }
  function undo() {
    const previous = past.value.at(-1); if (!previous || !workingDraft.value) return false
    const current = captureSnapshot(); past.value = past.value.slice(0, -1); future.value = [{ label: previous.label, snapshot: current }, ...future.value]
    restoreSnapshot(previous.snapshot); businessRevision.value += 1; return true
  }
  function redo() {
    const next = future.value[0]; if (!next || !workingDraft.value) return false
    const current = captureSnapshot(); future.value = future.value.slice(1); pushPast(next.label, current)
    restoreSnapshot(next.snapshot); businessRevision.value += 1; return true
  }
  function resetToOriginal() {
    if (!originalDraft.value) return false
    const changed = !workingDraft.value || !isSameFaultDraft(originalDraft.value, workingDraft.value)
    restoreSnapshot({ draft: originalDraft.value, identities: originalIdentities.value, placements: originalPlacements.value })
    past.value = []; future.value = []; if (changed) businessRevision.value += 1; return changed
  }
  function captureSnapshot(): FaultEditorSnapshot { return { draft: cloneFaultIsolationDraft(workingDraft.value!), identities: cloneFaultEditorIdentityState(identities.value), placements: cloneFaultEditorPlacementState(placements.value) } }
  function restoreSnapshot(snapshot: FaultEditorSnapshot) { workingDraft.value = cloneFaultIsolationDraft(snapshot.draft); identities.value = cloneFaultEditorIdentityState(snapshot.identities); placements.value = cloneFaultEditorPlacementState(snapshot.placements) }
  function pushPast(label: string, snapshot: FaultEditorSnapshot) { past.value = [...past.value, { label, snapshot: cloneSnapshot(snapshot) }].slice(-HISTORY_LIMIT) }
  return { originalDraft, workingDraft, identities, placements, isEditing, dirty, canUndo, canRedo, sessionKey, businessRevision, startSession, clearSession, enterEdit, exitEdit, applyDraftChange, applyStructureChange, replaceWorkingDraft, undo, redo, resetToOriginal }
}

function cloneSnapshot(snapshot: FaultEditorSnapshot): FaultEditorSnapshot { return { draft: cloneFaultIsolationDraft(snapshot.draft), identities: cloneFaultEditorIdentityState(snapshot.identities), placements: cloneFaultEditorPlacementState(snapshot.placements) } }
function emptyDraft(): FaultIsolationDraft { return { documentSummary: { faultCode: null, faultDescription: null }, entryStepId: '', isolationSteps: [], procedureEnds: [], unmappedItems: [], reviewIssues: [], sourceMap: [], status: 'READY', fingerprint: '' } }
