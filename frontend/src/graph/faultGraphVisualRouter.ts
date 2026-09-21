import { faultNodeGeometry } from './faultGraphGeometry'
import type { FaultDraftGraphEdge, FaultDraftGraphNode, FaultVisualAnchor } from './faultDraftGraphMapper'

type Point = { x: number; y: number }

/**
 * Converts hidden ELK block-port routes into routes that start/end on visible
 * shapes. Layout ports remain engine-only; this module never exposes them to SVG.
 */
export function adaptElkRoutes(nodes: FaultDraftGraphNode[], edges: FaultDraftGraphEdge[], elkRoutes: Map<string, Point[]>) {
  const anchors = buildVisualAnchors(nodes, edges)
  return edges.map((edge) => {
    const sourceAnchor = anchors.get(`${edge.id}::SOURCE`)
    const targetAnchor = anchors.get(`${edge.id}::TARGET`)
    const elkRoutePoints = elkRoutes.get(edge.id)
    const routePoints = edge.backEdge ? [] : sourceAnchor && targetAnchor
      ? adaptRoute(sourceAnchor, targetAnchor, elkRoutePoints ?? [], edge, nodes)
      : elkRoutePoints ?? []
    return {
      ...edge,
      sourceAnchor,
      targetAnchor,
      elkRoutePoints: elkRoutePoints?.map(copyPoint),
      routePoints,
      labelPoint: edge.label && routePoints.length ? branchLabelPoint(routePoints, sourceAnchor) : undefined,
    }
  })
}

/** Used after a manual node drag: anchors move with the node, no ELK rerun. */
export function manualVisualRoute(edge: FaultDraftGraphEdge, nodes: FaultDraftGraphNode[], allEdges: FaultDraftGraphEdge[]) {
  const anchors = buildVisualAnchors(nodes, allEdges)
  const sourceAnchor = anchors.get(`${edge.id}::SOURCE`)
  const targetAnchor = anchors.get(`${edge.id}::TARGET`)
  if (!sourceAnchor || !targetAnchor) return []
  if (edge.backEdge) return feedbackVisualRoute(edge, nodes, allEdges, anchors)
  const channelY = sourceAnchor.y + Math.max(34, (targetAnchor.y - sourceAnchor.y) / 2)
  return compact([sourceAnchor, { x: sourceAnchor.x, y: channelY }, { x: targetAnchor.x, y: channelY }, targetAnchor])
}

/** Routes only genuine DFS feedback edges outside the live node bounds. */
export function feedbackVisualRoute(edge: FaultDraftGraphEdge, nodes: FaultDraftGraphNode[], allEdges: FaultDraftGraphEdge[], suppliedAnchors?: Map<string, FaultVisualAnchor>) {
  const anchors = suppliedAnchors ?? buildVisualAnchors(nodes, allEdges)
  const source = anchors.get(`${edge.id}::SOURCE`); const target = anchors.get(`${edge.id}::TARGET`)
  if (!source || !target) return []
  const feedback = allEdges.filter((item) => item.backEdge).sort((left, right) => left.backRoute - right.backRoute || edgeOrder(left, right))
  const bounds = nodeBounds(nodes)
  const lanes = allocateFeedbackLanes(feedback, anchors, bounds)
  const lane = lanes.get(edge.id)
  if (!lane) return []
  const departureY = source.y + 30
  const arrivalY = target.y - 30
  return compact([source, { x: source.x, y: departureY }, { x: lane.x, y: departureY }, { x: lane.x, y: arrivalY }, { x: target.x, y: arrivalY }, target])
}

export function branchLabelPoint(points: Point[], source?: Point) {
  const horizontal = points.slice(1).map((point, index) => ({ from: points[index], to: point, index }))
    .filter((segment) => segment.from.y === segment.to.y && Math.abs(segment.to.x - segment.from.x) >= 18)
  // Labels follow the first individual departure segment when possible, instead
  // of collecting under the Question or on a hidden block-port distribution line.
  const segment = horizontal[0] ?? points.slice(1).map((point, index) => ({ from: points[index], to: point, index }))
    .filter((item) => item.from.y === item.to.y)
    .sort((left, right) => Math.abs(right.to.x - right.from.x) - Math.abs(left.to.x - left.from.x))[0]
  if (segment) {
    const length = Math.abs(segment.to.x - segment.from.x)
    const offset = Math.min(48, Math.max(36, length / 2))
    return { x: length <= 96 ? (segment.from.x + segment.to.x) / 2 : segment.from.x + Math.sign(segment.to.x - segment.from.x) * offset, y: segment.from.y }
  }
  const departure = source ?? points[0]
  return departure ? { x: departure.x + 28, y: departure.y + 30 } : { x: 0, y: 0 }
}

function buildVisualAnchors(nodes: FaultDraftGraphNode[], edges: FaultDraftGraphEdge[]) {
  const nodesById = new Map(nodes.map((node) => [node.id, node]))
  const anchors = new Map<string, FaultVisualAnchor>()
  edges.forEach((edge) => {
    const source = nodesById.get(edge.from); const target = nodesById.get(edge.to)
    if (!source || !target) return
    const outgoing = peers(edges, source.id, 'SOURCE'); const incoming = peers(edges, target.id, 'TARGET')
    anchors.set(`${edge.id}::SOURCE`, makeAnchor(source, edge, 'SOURCE', outgoing))
    anchors.set(`${edge.id}::TARGET`, makeAnchor(target, edge, 'TARGET', incoming))
  })
  return anchors
}

function peers(edges: FaultDraftGraphEdge[], nodeId: string, role: 'SOURCE' | 'TARGET') {
  return edges.filter((edge) => role === 'SOURCE' ? edge.from === nodeId : edge.to === nodeId).sort(edgeOrder)
}
function edgeOrder(left: FaultDraftGraphEdge, right: FaultDraftGraphEdge) {
  return (left.branchOrder ?? Number.MAX_SAFE_INTEGER) - (right.branchOrder ?? Number.MAX_SAFE_INTEGER) || left.id.localeCompare(right.id)
}
function makeAnchor(node: FaultDraftGraphNode, edge: FaultDraftGraphEdge, role: 'SOURCE' | 'TARGET', siblings: FaultDraftGraphEdge[]): FaultVisualAnchor {
  const order = Math.max(0, siblings.findIndex((item) => item.id === edge.id))
  const offset = distributedOffset(node, order, siblings.length)
  const geometry = faultNodeGeometry(node.kind)
  const side = role === 'SOURCE' ? 'BOTTOM' : 'TOP'
  let y = node.y + (role === 'SOURCE' ? geometry.height / 2 : -geometry.height / 2)
  if (node.kind === 'question') {
    // The Question is a CSS diamond. Move anchors up/down its true sloped edge,
    // rather than leaving a rectangular-bottom anchor visibly suspended below it.
    const slope = geometry.height / geometry.width
    y += (role === 'SOURCE' ? -1 : 1) * slope * Math.abs(offset)
  }
  return { id: `ANCHOR::${role}::${edge.id}`, nodeId: node.id, edgeId: edge.id, role, side, x: node.x + offset, y, order }
}
function distributedOffset(node: FaultDraftGraphNode, index: number, count: number) {
  if (count <= 1) return 0
  const geometry = faultNodeGeometry(node.kind)
  const usableHalfWidth = Math.max(12, geometry.width * (node.kind === 'question' ? .27 : .32))
  return -usableHalfWidth + index * (usableHalfWidth * 2 / (count - 1))
}
function adaptRoute(source: FaultVisualAnchor, target: FaultVisualAnchor, elkPoints: Point[], edge: FaultDraftGraphEdge, nodes: FaultDraftGraphNode[]) {
  // Prefer a direct visual-anchor lane whenever it is obstacle-free. This
  // deliberately drops all StepBlock port bends, which are what caused the
  // visible return hook / pseudo-bracket below Question in the screenshot.
  const direct = directAnchorRoute(source, target, elkPoints, edge)
  if (!intersectsForeignNode(direct, edge, nodes)) return direct
  if (!elkPoints.length) return direct
  // Drop ELK's first and last Block-port points. The remaining bends retain the
  // layered routing channels without rendering the StepBlock's distribution beam.
  const middle = elkPoints.slice(1, -1)
  if (!middle.length) return simpleRoute(source, target, edge)
  const first = middle[0]; const last = middle[middle.length - 1]
  const launchY = Math.max(source.y + 22 + (source.order ?? 0) * 7, first.y)
  const approachY = Math.min(target.y - 22 - (target.order ?? 0) * 7, last.y)
  const points: Point[] = [source, { x: source.x, y: launchY }, { x: first.x, y: launchY }]
  points.push(...middle)
  if (last.y !== approachY) points.push({ x: last.x, y: approachY })
  if (last.x !== target.x) points.push({ x: target.x, y: approachY })
  points.push(target)
  return compact(points)
}
function directAnchorRoute(source: FaultVisualAnchor, target: FaultVisualAnchor, elkPoints: Point[], edge: FaultDraftGraphEdge) {
  const sourceClearance = source.y + 30 + (source.order ?? 0) * 12
  const targetClearance = target.y - 26 - (target.order ?? 0) * 8
  const elkLane = elkHorizontalLanes(elkPoints)[0]
  const preferred = elkLane ?? (source.y + target.y) / 2
  const lane = Math.min(targetClearance, Math.max(sourceClearance, preferred))
  return compact([source, { x: source.x, y: lane }, { x: target.x, y: lane }, target])
}
function simpleRoute(source: FaultVisualAnchor, target: FaultVisualAnchor, edge: FaultDraftGraphEdge) {
  const channelY = source.y + Math.max(34 + (source.order ?? 0) * 7, (target.y - source.y) / 2)
  return compact([source, { x: source.x, y: channelY }, { x: target.x, y: channelY }, target])
}
function elkHorizontalLanes(points: Point[]) {
  return points.slice(1).map((point, index) => ({ from: points[index], to: point }))
    .filter((segment) => segment.from.y === segment.to.y && segment.from.x !== segment.to.x)
    .map((segment) => segment.from.y)
}
function intersectsForeignNode(points: Point[], edge: FaultDraftGraphEdge, nodes: FaultDraftGraphNode[]) {
  return points.slice(1).some((to, index) => nodes.some((node) => {
    if (node.id === edge.from || node.id === edge.to) return false
    const geometry = faultNodeGeometry(node.kind)
    const left = node.x - geometry.width / 2 - 7; const right = node.x + geometry.width / 2 + 7
    const top = node.y - geometry.height / 2 - 7; const bottom = node.y + geometry.height / 2 + 7
    const from = points[index]
    if (from.y === to.y) return from.y > top && from.y < bottom && overlaps(from.x, to.x, left, right)
    if (from.x === to.x) return from.x > left && from.x < right && overlaps(from.y, to.y, top, bottom)
    return true
  }))
}
function overlaps(first: number, second: number, left: number, right: number) {
  return Math.min(Math.max(first, second), Math.max(left, right)) > Math.max(Math.min(first, second), Math.min(left, right))
}
function compact(points: Point[]) {
  return points.map(copyPoint).filter((point, index, all) => index === 0 || point.x !== all[index - 1].x || point.y !== all[index - 1].y)
}
function nodeBounds(nodes: FaultDraftGraphNode[]) {
  if (!nodes.length) return { minX: 0, maxX: 0 }
  return nodes.reduce((bounds, node) => {
    const geometry = faultNodeGeometry(node.kind)
    return { minX: Math.min(bounds.minX, node.x - geometry.width / 2), maxX: Math.max(bounds.maxX, node.x + geometry.width / 2) }
  }, { minX: Number.POSITIVE_INFINITY, maxX: Number.NEGATIVE_INFINITY })
}
function allocateFeedbackLanes(edges: FaultDraftGraphEdge[], anchors: Map<string, FaultVisualAnchor>, bounds: { minX: number; maxX: number }) {
  const leftCount = { value: 0 }; const rightCount = { value: 0 }
  const lanes = new Map<string, { x: number }>()
  edges.forEach((edge) => {
    const source = anchors.get(`${edge.id}::SOURCE`); const target = anchors.get(`${edge.id}::TARGET`)
    if (!source || !target) return
    const leftDistance = (source.x - bounds.minX) + (target.x - bounds.minX)
    const rightDistance = (bounds.maxX - source.x) + (bounds.maxX - target.x)
    const left = leftDistance <= rightDistance
    const index = left ? leftCount.value++ : rightCount.value++
    lanes.set(edge.id, { x: left ? bounds.minX - 48 - index * 46 : bounds.maxX + 48 + index * 46 })
  })
  return lanes
}
function copyPoint(point: Point): Point { return { x: point.x, y: point.y } }
