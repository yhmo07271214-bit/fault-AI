import type { FaultDraftGraphEdge, FaultDraftGraphNode } from '../../graph/faultDraftGraphMapper'

export type FaultGraphSelection =
  | { type: 'node'; value: FaultDraftGraphNode }
  | { type: 'edge'; value: FaultDraftGraphEdge }
