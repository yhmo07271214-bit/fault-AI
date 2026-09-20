import { computed, ref } from 'vue'
import type { FaultIsolationDraft } from '../types/fault'
import { cloneFaultIsolationDraft } from './faultDraftClone'
import { isSameFaultDraft } from './faultDraftCompare'

export interface FaultDraftHistoryEntry { label: string; draft: FaultIsolationDraft }

const HISTORY_LIMIT = 50

/** Business-only editor state. Viewport, selection and manual graph positions stay outside this session. */
export function useFaultEditorSession() {
  const originalDraft = ref<FaultIsolationDraft | null>(null)
  const workingDraft = ref<FaultIsolationDraft | null>(null)
  const past = ref<FaultDraftHistoryEntry[]>([])
  const future = ref<FaultDraftHistoryEntry[]>([])
  const isEditing = ref(false)
  const sessionKey = ref(0)
  const businessRevision = ref(0)
  const dirty = computed(() => Boolean(originalDraft.value && workingDraft.value && !isSameFaultDraft(originalDraft.value, workingDraft.value)))
  const canUndo = computed(() => past.value.length > 0)
  const canRedo = computed(() => future.value.length > 0)

  function startSession(draft: FaultIsolationDraft) {
    originalDraft.value = cloneFaultIsolationDraft(draft)
    workingDraft.value = cloneFaultIsolationDraft(draft)
    past.value = []; future.value = []; isEditing.value = false; sessionKey.value += 1
  }
  function clearSession() {
    originalDraft.value = null; workingDraft.value = null; past.value = []; future.value = []; isEditing.value = false; sessionKey.value += 1
  }
  function enterEdit() { if (workingDraft.value) isEditing.value = true }
  function exitEdit() { isEditing.value = false }
  function applyDraftChange(label: string, updater: (draft: FaultIsolationDraft) => void) {
    const current = workingDraft.value
    if (!current) return false
    const next = cloneFaultIsolationDraft(current)
    updater(next)
    if (isSameFaultDraft(current, next)) return false
    pushPast(label, current)
    workingDraft.value = next; future.value = []; businessRevision.value += 1
    return true
  }
  function replaceWorkingDraft(label: string, next: FaultIsolationDraft) {
    const current = workingDraft.value
    if (!current || isSameFaultDraft(current, next)) return false
    pushPast(label, current)
    workingDraft.value = cloneFaultIsolationDraft(next); future.value = []; businessRevision.value += 1
    return true
  }
  function undo() {
    const previous = past.value.at(-1); const current = workingDraft.value
    if (!previous || !current) return false
    past.value = past.value.slice(0, -1)
    future.value = [{ label: previous.label, draft: cloneFaultIsolationDraft(current) }, ...future.value]
    workingDraft.value = cloneFaultIsolationDraft(previous.draft); businessRevision.value += 1
    return true
  }
  function redo() {
    const next = future.value[0]; const current = workingDraft.value
    if (!next || !current) return false
    future.value = future.value.slice(1)
    pushPast(next.label, current)
    workingDraft.value = cloneFaultIsolationDraft(next.draft); businessRevision.value += 1
    return true
  }
  function resetToOriginal() {
    if (!originalDraft.value) return false
    const changed = !workingDraft.value || !isSameFaultDraft(originalDraft.value, workingDraft.value)
    workingDraft.value = cloneFaultIsolationDraft(originalDraft.value)
    past.value = []; future.value = []
    if (changed) businessRevision.value += 1
    return changed
  }
  function pushPast(label: string, draft: FaultIsolationDraft) {
    past.value = [...past.value, { label, draft: cloneFaultIsolationDraft(draft) }].slice(-HISTORY_LIMIT)
  }

  return { originalDraft, workingDraft, isEditing, dirty, canUndo, canRedo, sessionKey, businessRevision, startSession, clearSession, enterEdit, exitEdit, applyDraftChange, replaceWorkingDraft, undo, redo, resetToOriginal }
}
