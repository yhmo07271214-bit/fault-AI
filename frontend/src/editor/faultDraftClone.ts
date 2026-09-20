import { toRaw } from 'vue'
import type { FaultIsolationDraft } from '../types/fault'

/** Keeps recognition output immutable while an editor session owns its own copy. */
export function cloneFaultIsolationDraft(draft: FaultIsolationDraft): FaultIsolationDraft {
  // ref() exposes a reactive Proxy; structuredClone accepts the original DTO only.
  const source = toRaw(draft)
  if (typeof structuredClone === 'function') return structuredClone(source)
  return JSON.parse(JSON.stringify(source)) as FaultIsolationDraft
}
