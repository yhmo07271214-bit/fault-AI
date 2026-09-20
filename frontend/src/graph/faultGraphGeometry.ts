import type { FaultDraftGraphNodeKind } from './faultDraftGraphMapper'

/** Shared visual geometry: layout, SVG routes and DOM nodes use the same bounds. */
export type FaultNodeGeometry = { width: number; height: number }

const GEOMETRY: Record<FaultDraftGraphNodeKind, FaultNodeGeometry> = {
  action: { width: 188, height: 90 },
  question: { width: 174, height: 110 },
  end: { width: 188, height: 90 },
  'unresolved-placeholder': { width: 188, height: 90 },
}

export function faultNodeGeometry(kind: FaultDraftGraphNodeKind): FaultNodeGeometry {
  return GEOMETRY[kind]
}
