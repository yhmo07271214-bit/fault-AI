import type { FaultDraftGraphEdge, FaultDraftGraphNode } from './faultDraftGraphMapper'

/** Display blocks are the business-level topology used by the ELK layout. */
export function faultGraphBlockId(node: FaultDraftGraphNode) {
  return (node.kind === 'action' || node.kind === 'question') && node.belongToStepId
    ? `STEP::${node.belongToStepId}`
    : `BLOCK::${node.id}`
}

export type FaultGraphTopology = {
  blockByNode: Map<string, string>
  blockOrder: string[]
  feedbackEdgeIds: Set<string>
}
type DfsColor = 'WHITE' | 'GRAY' | 'BLACK'

/**
 * Classifies only real cycle-closing branch edges. SCC membership is deliberately
 * not enough: forward, cross and fan-in edges inside an SCC stay in the ELK DAG.
 */
export function classifyFaultGraphTopology(nodes: FaultDraftGraphNode[], edges: FaultDraftGraphEdge[], entryStepId?: string | null): FaultGraphTopology {
  const blockByNode = new Map(nodes.map((node) => [node.id, faultGraphBlockId(node)]))
  const blocks = [...new Set(blockByNode.values())]
  const branchEdges = edges.filter((edge) => edge.kind === 'branch' && blockByNode.has(edge.from) && blockByNode.has(edge.to))
  const outgoing = new Map(blocks.map((id) => [id, [] as FaultDraftGraphEdge[]]))
  branchEdges.forEach((edge) => {
    const source = blockByNode.get(edge.from)!
    outgoing.get(source)!.push(edge)
  })
  outgoing.forEach((items) => items.sort(branchOrder))

  const colors = new Map<string, DfsColor>(blocks.map((id) => [id, 'WHITE']))
  const feedbackEdgeIds = new Set<string>()
  const blockOrder: string[] = []
  const visit = (blockId: string) => {
    colors.set(blockId, 'GRAY')
    blockOrder.push(blockId)
    for (const edge of outgoing.get(blockId) ?? []) {
      const target = blockByNode.get(edge.to)!
      const color = colors.get(target) ?? 'WHITE'
      if (color === 'GRAY') feedbackEdgeIds.add(edge.id)
      else if (color === 'WHITE') visit(target)
    }
    colors.set(blockId, 'BLACK')
  }

  const entryBlock = entryStepId ? `STEP::${entryStepId}` : undefined
  if (entryBlock && colors.has(entryBlock)) visit(entryBlock)
  blocks.slice().sort().forEach((blockId) => { if (colors.get(blockId) === 'WHITE') visit(blockId) })
  return { blockByNode, blockOrder, feedbackEdgeIds }
}

export function applyFaultGraphTopology(nodes: FaultDraftGraphNode[], edges: FaultDraftGraphEdge[], entryStepId?: string | null) {
  const topology = classifyFaultGraphTopology(nodes, edges, entryStepId)
  let backRoute = 0
  return {
    topology,
    edges: edges.map((edge) => {
      const backEdge = edge.kind === 'branch' && topology.feedbackEdgeIds.has(edge.id)
      return { ...edge, backEdge, backRoute: backEdge ? backRoute++ : -1 }
    }),
  }
}

function branchOrder(left: FaultDraftGraphEdge, right: FaultDraftGraphEdge) {
  return (left.branchOrder ?? Number.MAX_SAFE_INTEGER) - (right.branchOrder ?? Number.MAX_SAFE_INTEGER) || left.id.localeCompare(right.id)
}
