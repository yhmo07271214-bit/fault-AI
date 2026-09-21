import ELK, { type ElkExtendedEdge, type ElkNode, type ElkPoint } from 'elkjs/lib/elk.bundled.js'
import { faultNodeGeometry } from './faultGraphGeometry'
import { applyFaultGraphTopology, faultGraphBlockId } from './faultGraphTopology'
import { adaptElkRoutes, branchLabelPoint, feedbackVisualRoute } from './faultGraphVisualRouter'
import { cleanupOrthogonalRoutes, detectRouteIssues } from './faultGraphRouteCleanup'
import type { FaultDraftGraph, FaultDraftGraphEdge, FaultDraftGraphNode } from './faultDraftGraphMapper'

type Point = { x: number; y: number }
type Block = { id: string; nodeIds: string[]; width: number; height: number; localNodes: Map<string, Point> }
const PADDING = 76
const BLOCK_PADDING_X = 24
const BLOCK_PADDING_Y = 22
const INTERNAL_GAP = 20
const NORMAL_NODE_GAP = 96
const NORMAL_LAYER_GAP = 150
const COMPLEX_NODE_GAP = 120
const COMPLEX_LAYER_GAP = 180

/** Layout the acyclic business skeleton, then add only DFS cycle-closing branches as outer lanes. */
export async function layoutFaultGraphWithElk(fallbackGraph: FaultDraftGraph, entryStepId?: string | null): Promise<{ graph: FaultDraftGraph; graphLayoutMs: number }> {
  const startedAt = performance.now()
  const classified = applyFaultGraphTopology(fallbackGraph.nodes, fallbackGraph.edges, entryStepId)
  const blocks = createBlocks(fallbackGraph.nodes, classified.topology.blockOrder)
  const blockById = new Map(blocks.map((block) => [block.id, block]))
  const normalBranches = classified.edges.filter((edge) => edge.kind === 'branch' && !edge.backEdge)
  const complex = blocks.length >= 9 || normalBranches.length >= 9
  try {
    const result = await new ELK().layout({
      id: 'FAULT_DRAFT_BLOCKS',
      children: blocks.map((block): ElkNode => ({ id: block.id, width: block.width, height: block.height, ports: portsForBlock(block.id, normalBranches, classified.topology.blockByNode), layoutOptions: { 'org.eclipse.elk.portConstraints': 'FIXED_ORDER' } })),
      edges: normalBranches.map((edge): ElkExtendedEdge => ({ id: edge.id, sources: [`OUT::${edge.id}`], targets: [`IN::${edge.id}`] })),
      layoutOptions: {
        'elk.algorithm': 'layered', 'elk.direction': 'DOWN', 'elk.edgeRouting': 'ORTHOGONAL',
        'elk.spacing.nodeNode': String(complex ? COMPLEX_NODE_GAP : NORMAL_NODE_GAP),
        'elk.layered.spacing.nodeNodeBetweenLayers': String(complex ? COMPLEX_LAYER_GAP : NORMAL_LAYER_GAP),
        'elk.layered.considerModelOrder': 'NODES_AND_EDGES', 'elk.layered.crossingMinimization.strategy': 'LAYER_SWEEP',
      },
    })
    const laidOutBlocks = new Map((result.children ?? []).map((block) => [block.id, block]))
    const positionedNodes = fallbackGraph.nodes.map((node) => {
      const block = blockById.get(classified.topology.blockByNode.get(node.id)!)!
      const laidOut = laidOutBlocks.get(block.id)!
      const local = block.localNodes.get(node.id)!
      return { ...node, x: (laidOut.x ?? 0) + local.x, y: (laidOut.y ?? 0) + local.y }
    })
    const routeById = new Map((result.edges ?? []).map((edge) => [edge.id, sectionPoints(edge)]))
    const cleanup = cleanupOrthogonalRoutes(positionedNodes, adaptElkRoutes(positionedNodes, classified.edges, routeById))
    const graph = normalizeBounds({ ...fallbackGraph, nodes: positionedNodes, edges: addFeedbackRoutes(positionedNodes, cleanup.edges) })
    logLayoutDiagnostics(graph, blocks.length, normalBranches.length, classified.edges.filter((edge) => edge.backEdge).length, cleanup.metrics)
    return { graph, graphLayoutMs: performance.now() - startedAt }
  } catch (error) {
    // Only a real ELK failure reaches this fallback. Feedback stays DFS-classified.
    console.warn('Fault graph ELK layout failed; using deterministic visual fallback.', error)
    const cleanup = cleanupOrthogonalRoutes(fallbackGraph.nodes, adaptElkRoutes(fallbackGraph.nodes, classified.edges, new Map()))
    const graph = normalizeBounds({ ...fallbackGraph, edges: addFeedbackRoutes(fallbackGraph.nodes, cleanup.edges) })
    logLayoutDiagnostics(graph, blocks.length, normalBranches.length, classified.edges.filter((edge) => edge.backEdge).length, cleanup.metrics)
    return { graph, graphLayoutMs: performance.now() - startedAt }
  }
}

function addFeedbackRoutes(nodes: FaultDraftGraphNode[], edges: FaultDraftGraphEdge[]) {
  return edges.map((edge) => {
    if (!edge.backEdge) return edge
    const routePoints = feedbackVisualRoute(edge, nodes, edges)
    return { ...edge, routePoints, labelPoint: edge.label ? branchLabelPoint(routePoints, routePoints[0]) : undefined }
  })
}

function createBlocks(nodes: FaultDraftGraphNode[], orderedIds: string[]): Block[] {
  const groups = new Map<string, FaultDraftGraphNode[]>()
  nodes.forEach((node) => { const id = faultGraphBlockId(node); groups.set(id, [...(groups.get(id) ?? []), node]) })
  const blocks = new Map<string, Block>()
  groups.forEach((group, id) => {
    const stepNodes = group.filter((node) => node.kind === 'action' || node.kind === 'question')
    if (!stepNodes.length) { blocks.set(id, singleNodeBlock(group[0])); return }
    const actions = stepNodes.filter((node) => node.kind === 'action').sort((left, right) => (left.actionIndex ?? 0) - (right.actionIndex ?? 0))
    const question = stepNodes.find((node) => node.kind === 'question')
    const sequence = question ? [...actions, question] : actions
    const width = Math.max(...sequence.map((node) => faultNodeGeometry(node.kind).width)) + BLOCK_PADDING_X * 2
    let cursorY = BLOCK_PADDING_Y
    const localNodes = new Map<string, Point>()
    sequence.forEach((node, index) => { const geometry = faultNodeGeometry(node.kind); localNodes.set(node.id, { x: width / 2, y: cursorY + geometry.height / 2 }); cursorY += geometry.height + (index + 1 < sequence.length ? INTERNAL_GAP : 0) })
    blocks.set(id, { id, nodeIds: sequence.map((node) => node.id), width, height: cursorY + BLOCK_PADDING_Y, localNodes })
  })
  return [...orderedIds, ...[...blocks.keys()].filter((id) => !orderedIds.includes(id)).sort()].map((id) => blocks.get(id)!).filter(Boolean)
}

function singleNodeBlock(node: FaultDraftGraphNode): Block {
  const geometry = faultNodeGeometry(node.kind)
  return { id: faultGraphBlockId(node), nodeIds: [node.id], width: geometry.width + BLOCK_PADDING_X * 2, height: geometry.height + BLOCK_PADDING_Y * 2, localNodes: new Map([[node.id, { x: BLOCK_PADDING_X + geometry.width / 2, y: BLOCK_PADDING_Y + geometry.height / 2 }]]) }
}
function portsForBlock(blockId: string, branches: FaultDraftGraphEdge[], blockByNode: Map<string, string>) {
  const outgoing = branches.filter((edge) => blockByNode.get(edge.from) === blockId).sort(branchOrder)
  const incoming = branches.filter((edge) => blockByNode.get(edge.to) === blockId).sort(branchOrder)
  return [...outgoing.map((edge, index) => ({ id: `OUT::${edge.id}`, width: 1, height: 1, layoutOptions: { 'org.eclipse.elk.port.side': 'SOUTH', 'org.eclipse.elk.port.index': String(index) } })), ...incoming.map((edge, index) => ({ id: `IN::${edge.id}`, width: 1, height: 1, layoutOptions: { 'org.eclipse.elk.port.side': 'NORTH', 'org.eclipse.elk.port.index': String(index) } }))]
}
function branchOrder(left: FaultDraftGraphEdge, right: FaultDraftGraphEdge) { return (left.branchOrder ?? Number.MAX_SAFE_INTEGER) - (right.branchOrder ?? Number.MAX_SAFE_INTEGER) || left.id.localeCompare(right.id) }
function sectionPoints(edge: ElkExtendedEdge): Point[] { const section = edge.sections?.[0]; return section ? [section.startPoint, ...(section.bendPoints ?? []), section.endPoint].map(copyPoint) : [] }
function copyPoint(point: ElkPoint): Point { return { x: point.x, y: point.y } }
function logLayoutDiagnostics(graph: FaultDraftGraph, blockCount: number, elkEdgeCount: number, feedbackEdgeCount: number, cleanup: { beforeCrossings: number; afterCrossings: number; beforeOverlaps: number; afterOverlaps: number }) {
  if (!import.meta.env?.DEV) return
  const issues = detectRouteIssues(graph.edges)
  console.debug('Fault graph layout', { blockCount, branchCount: graph.edges.filter((edge) => edge.kind === 'branch').length, feedbackEdgeCount, elkEdgeCount, routeCrossings: issues.filter((issue) => issue.kind === 'CROSSING').length, routeOverlaps: issues.filter((issue) => issue.kind === 'OVERLAP').length, graphWidth: graph.width, graphHeight: graph.height, cleanup })
}
function normalizeBounds(graph: FaultDraftGraph): FaultDraftGraph {
  const points: Point[] = []
  graph.nodes.forEach((node) => { const geometry = faultNodeGeometry(node.kind); points.push({ x: node.x - geometry.width / 2, y: node.y - geometry.height / 2 }, { x: node.x + geometry.width / 2, y: node.y + geometry.height / 2 }) })
  graph.edges.forEach((edge) => { points.push(...(edge.routePoints ?? [])); if (edge.labelPoint) { const halfWidth = Math.max(34, edge.label.length * 8 + 18) / 2; points.push({ x: edge.labelPoint.x - halfWidth, y: edge.labelPoint.y - 12 }, { x: edge.labelPoint.x + halfWidth, y: edge.labelPoint.y + 12 }) } })
  const minX = Math.min(...points.map((point) => point.x), 0); const minY = Math.min(...points.map((point) => point.y), 0); const shiftX = PADDING - minX; const shiftY = PADDING - minY
  const shiftedNodes = graph.nodes.map((node) => ({ ...node, x: node.x + shiftX, y: node.y + shiftY })); const shiftPoint = (point: Point) => ({ x: point.x + shiftX, y: point.y + shiftY }); const shiftAnchor = <T extends { x: number; y: number }>(anchor: T | undefined) => anchor && { ...anchor, ...shiftPoint(anchor) }
  const shiftedEdges = graph.edges.map((edge) => ({ ...edge, routePoints: edge.routePoints?.map(shiftPoint), elkRoutePoints: edge.elkRoutePoints?.map(shiftPoint), labelPoint: edge.labelPoint && shiftPoint(edge.labelPoint), sourceAnchor: shiftAnchor(edge.sourceAnchor), targetAnchor: shiftAnchor(edge.targetAnchor) }))
  const maxX = Math.max(...points.map((point) => point.x)) + shiftX + PADDING; const maxY = Math.max(...points.map((point) => point.y)) + shiftY + PADDING
  return { ...graph, nodes: shiftedNodes, edges: shiftedEdges, width: Math.max(680, maxX), height: Math.max(340, maxY) }
}
