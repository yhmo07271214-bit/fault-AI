import ELK, { type ElkExtendedEdge, type ElkNode, type ElkPoint } from 'elkjs/lib/elk.bundled.js'
import { faultNodeGeometry } from './faultGraphGeometry'
import { adaptElkRoutes } from './faultGraphVisualRouter'
import { cleanupOrthogonalRoutes } from './faultGraphRouteCleanup'
import type { FaultDraftGraph, FaultDraftGraphEdge, FaultDraftGraphNode } from './faultDraftGraphMapper'

type Point = { x: number; y: number }
type Block = { id: string; nodeIds: string[]; width: number; height: number; localNodes: Map<string, Point> }

const PADDING = 76
const BLOCK_PADDING_X = 24
const BLOCK_PADDING_Y = 22
const INTERNAL_GAP = 20

/**
 * ELK is deliberately fed Step blocks rather than the individual Action and
 * Question shapes. That keeps a Step's internal sequence intact, while ELK
 * solves only the business-level branch topology and its port-aware routing.
 */
export async function layoutFaultGraphWithElk(fallbackGraph: FaultDraftGraph): Promise<{ graph: FaultDraftGraph; graphLayoutMs: number }> {
  const startedAt = performance.now()
  // The previous SCC layout remains a deterministic, safe fallback for cycles.
  if (fallbackGraph.edges.some((edge) => edge.backEdge)) return { graph: fallbackGraph, graphLayoutMs: performance.now() - startedAt }

  const blocks = createBlocks(fallbackGraph.nodes)
  const blockByNode = new Map<string, string>()
  blocks.forEach((block) => block.nodeIds.forEach((id) => blockByNode.set(id, block.id)))
  const branches = fallbackGraph.edges.filter((edge) => edge.kind === 'branch')
  const elkNodes = blocks.map((block): ElkNode => ({
    id: block.id,
    width: block.width,
    height: block.height,
    ports: portsForBlock(block.id, branches, blockByNode),
    layoutOptions: {
      'org.eclipse.elk.portConstraints': 'FIXED_ORDER',
    },
  }))
  const elkEdges: ElkExtendedEdge[] = branches.map((edge) => ({
    id: edge.id,
    sources: [`OUT::${edge.id}`],
    targets: [`IN::${edge.id}`],
  }))
  const elk = new ELK()
  const result = await elk.layout({
    id: 'FAULT_DRAFT_BLOCKS',
    children: elkNodes,
    edges: elkEdges,
    layoutOptions: {
      'elk.algorithm': 'layered',
      'elk.direction': 'DOWN',
      'elk.edgeRouting': 'ORTHOGONAL',
      'elk.spacing.nodeNode': '70',
      'elk.layered.spacing.nodeNodeBetweenLayers': '120',
      'elk.layered.considerModelOrder': 'NODES_AND_EDGES',
      'elk.layered.crossingMinimization.strategy': 'LAYER_SWEEP',
    },
  })
  const laidOutBlocks = new Map((result.children ?? []).map((block) => [block.id, block]))
  const positionedNodes: FaultDraftGraphNode[] = fallbackGraph.nodes.map((node) => {
    const block = blocks.find((item) => item.id === blockByNode.get(node.id))!
    const laidOut = laidOutBlocks.get(block.id)!
    const local = block.localNodes.get(node.id)!
    return { ...node, x: (laidOut.x ?? 0) + local.x, y: (laidOut.y ?? 0) + local.y }
  })
  const routeById = new Map((result.edges ?? []).map((edge) => [edge.id, sectionPoints(edge)]))
  const routedEdges = adaptElkRoutes(positionedNodes, fallbackGraph.edges, routeById)
  const cleanup = cleanupOrthogonalRoutes(positionedNodes, routedEdges)
  if (import.meta.env.DEV) console.debug('Fault graph route cleanup', cleanup.metrics)
  const edges = cleanup.edges
  const graph = normalizeBounds({ ...fallbackGraph, nodes: positionedNodes, edges })
  return { graph, graphLayoutMs: performance.now() - startedAt }
}

function createBlocks(nodes: FaultDraftGraphNode[]): Block[] {
  const steps = new Map<string, FaultDraftGraphNode[]>()
  const blocks: Block[] = []
  nodes.forEach((node) => {
    if (node.kind === 'action' || node.kind === 'question') {
      const key = node.belongToStepId ?? node.id
      steps.set(key, [...(steps.get(key) ?? []), node])
      return
    }
    blocks.push(singleNodeBlock(node))
  })
  for (const [stepId, stepNodes] of [...steps.entries()].sort(([left], [right]) => left.localeCompare(right))) {
    // Editor IDs stay stable through insertion/deletion; visual step order follows the business array.
    const actions = stepNodes.filter((node) => node.kind === 'action').sort((left, right) => (left.actionIndex ?? 0) - (right.actionIndex ?? 0))
    const question = stepNodes.find((node) => node.kind === 'question')
    const sequence = question ? [...actions, question] : actions
    const width = Math.max(...sequence.map((node) => faultNodeGeometry(node.kind).width)) + BLOCK_PADDING_X * 2
    let cursorY = BLOCK_PADDING_Y
    const localNodes = new Map<string, Point>()
    sequence.forEach((node, index) => {
      const geometry = faultNodeGeometry(node.kind)
      localNodes.set(node.id, { x: width / 2, y: cursorY + geometry.height / 2 })
      cursorY += geometry.height + (index + 1 < sequence.length ? INTERNAL_GAP : 0)
    })
    blocks.push({ id: `STEP::${stepId}`, nodeIds: sequence.map((node) => node.id), width, height: cursorY + BLOCK_PADDING_Y, localNodes })
  }
  return blocks
}

function singleNodeBlock(node: FaultDraftGraphNode): Block {
  const geometry = faultNodeGeometry(node.kind)
  return {
    id: `BLOCK::${node.id}`,
    nodeIds: [node.id],
    width: geometry.width + BLOCK_PADDING_X * 2,
    height: geometry.height + BLOCK_PADDING_Y * 2,
    localNodes: new Map([[node.id, { x: BLOCK_PADDING_X + geometry.width / 2, y: BLOCK_PADDING_Y + geometry.height / 2 }]]),
  }
}

function portsForBlock(blockId: string, branches: FaultDraftGraphEdge[], blockByNode: Map<string, string>) {
  const outgoing = branches.filter((edge) => blockByNode.get(edge.from) === blockId).sort(branchOrder)
  const incoming = branches.filter((edge) => blockByNode.get(edge.to) === blockId).sort(branchOrder)
  return [
    ...outgoing.map((edge, index) => ({ id: `OUT::${edge.id}`, width: 1, height: 1, layoutOptions: {
      'org.eclipse.elk.port.side': 'SOUTH', 'org.eclipse.elk.port.index': String(index),
    } })),
    ...incoming.map((edge, index) => ({ id: `IN::${edge.id}`, width: 1, height: 1, layoutOptions: {
      'org.eclipse.elk.port.side': 'NORTH', 'org.eclipse.elk.port.index': String(index),
    } })),
  ]
}

function branchOrder(left: FaultDraftGraphEdge, right: FaultDraftGraphEdge) {
  return (left.branchOrder ?? Number.MAX_SAFE_INTEGER) - (right.branchOrder ?? Number.MAX_SAFE_INTEGER) || left.id.localeCompare(right.id)
}
function sectionPoints(edge: ElkExtendedEdge): Point[] {
  const section = edge.sections?.[0]
  return section ? [section.startPoint, ...(section.bendPoints ?? []), section.endPoint].map(copyPoint) : []
}
function copyPoint(point: ElkPoint): Point { return { x: point.x, y: point.y } }
function normalizeBounds(graph: FaultDraftGraph): FaultDraftGraph {
  const points: Point[] = []
  graph.nodes.forEach((node) => {
    const geometry = faultNodeGeometry(node.kind)
    points.push({ x: node.x - geometry.width / 2, y: node.y - geometry.height / 2 }, { x: node.x + geometry.width / 2, y: node.y + geometry.height / 2 })
  })
  graph.edges.forEach((edge) => {
    points.push(...(edge.routePoints ?? []))
    if (edge.labelPoint) { const halfWidth = Math.max(34, edge.label.length * 8 + 18) / 2; points.push({ x: edge.labelPoint.x - halfWidth, y: edge.labelPoint.y - 12 }, { x: edge.labelPoint.x + halfWidth, y: edge.labelPoint.y + 12 }) }
  })
  const minX = Math.min(...points.map((point) => point.x), 0); const minY = Math.min(...points.map((point) => point.y), 0)
  const shiftX = PADDING - minX; const shiftY = PADDING - minY
  const shiftedNodes = graph.nodes.map((node) => ({ ...node, x: node.x + shiftX, y: node.y + shiftY }))
  const shiftPoint = (point: Point) => ({ x: point.x + shiftX, y: point.y + shiftY })
  const shiftAnchor = <T extends { x: number; y: number }>(anchor: T | undefined) => anchor && { ...anchor, ...shiftPoint(anchor) }
  const shiftedEdges = graph.edges.map((edge) => ({
    ...edge,
    routePoints: edge.routePoints?.map(shiftPoint),
    elkRoutePoints: edge.elkRoutePoints?.map(shiftPoint),
    labelPoint: edge.labelPoint && shiftPoint(edge.labelPoint),
    sourceAnchor: shiftAnchor(edge.sourceAnchor),
    targetAnchor: shiftAnchor(edge.targetAnchor),
  }))
  const maxX = Math.max(...points.map((point) => point.x)) + shiftX + PADDING; const maxY = Math.max(...points.map((point) => point.y)) + shiftY + PADDING
  return { ...graph, nodes: shiftedNodes, edges: shiftedEdges, width: Math.max(680, maxX), height: Math.max(340, maxY) }
}
