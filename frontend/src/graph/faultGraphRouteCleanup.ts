import { branchLabelPoint } from './faultGraphVisualRouter'
import { faultNodeGeometry } from './faultGraphGeometry'
import type { FaultDraftGraphEdge, FaultDraftGraphNode } from './faultDraftGraphMapper'

type Point = { x: number; y: number }
type Segment = { from: Point; to: Point; horizontal: boolean; vertical: boolean }
export type RouteIssue = { kind: 'CROSSING' | 'OVERLAP'; edgeIds: [string, string]; point?: Point; overlapLength?: number }
export type RouteCleanupMetrics = { beforeCrossings: number; afterCrossings: number; beforeOverlaps: number; afterOverlaps: number; cleanupMs: number }

const LANE_SPACING = 20
const ENDPOINT_SAFETY_RADIUS = 16
const MIN_OVERLAP = 36
const NODE_SAFETY_MARGIN = 7

/** Detects only final orthogonal SVG routes; hidden ELK port geometry is excluded. */
export function detectEdgeCrossings(edges: FaultDraftGraphEdge[]) { return detectRouteIssues(edges).filter((issue) => issue.kind === 'CROSSING') }
export function detectEdgeOverlaps(edges: FaultDraftGraphEdge[]) { return detectRouteIssues(edges).filter((issue) => issue.kind === 'OVERLAP') }
export function detectRouteIssues(edges: FaultDraftGraphEdge[]): RouteIssue[] {
  const issues: RouteIssue[] = []
  const visible = edges.filter((edge) => (edge.routePoints?.length ?? 0) > 1)
  for (let leftIndex = 0; leftIndex < visible.length; leftIndex += 1) {
    for (let rightIndex = leftIndex + 1; rightIndex < visible.length; rightIndex += 1) {
      const left = visible[leftIndex]; const right = visible[rightIndex]
      segments(left.routePoints!).forEach((leftSegment) => segments(right.routePoints!).forEach((rightSegment) => {
        const crossing = perpendicularIntersection(leftSegment, rightSegment)
        if (crossing && !isAllowedEndpointContact(left, right, crossing)) issues.push({ kind: 'CROSSING', edgeIds: [left.id, right.id], point: crossing })
        const overlapLength = parallelOverlap(leftSegment, rightSegment)
        if (overlapLength > MIN_OVERLAP && !isAllowedOverlap(left, right, leftSegment, rightSegment)) issues.push({ kind: 'OVERLAP', edgeIds: [left.id, right.id], overlapLength })
      }))
    }
  }
  return uniqueIssues(issues)
}

/** Two bounded deterministic passes: sibling branches first, then remaining global conflicts. */
export function cleanupOrthogonalRoutes(nodes: FaultDraftGraphNode[], sourceEdges: FaultDraftGraphEdge[]) {
  const startedAt = performance.now()
  const feedback = sourceEdges.filter((edge) => edge.backEdge).map((edge) => ({ ...edge, routePoints: edge.routePoints?.map(copyPoint) }))
  let edges: FaultDraftGraphEdge[] = sourceEdges.filter((edge) => !edge.backEdge).map((edge) => ({ ...edge, routePoints: edge.routePoints?.map(copyPoint) }))
  const before = detectRouteIssues([...edges, ...feedback])
  const siblingGroups = new Map<string, FaultDraftGraphEdge[]>()
  edges.filter((edge) => edge.kind === 'branch').forEach((edge) => siblingGroups.set(edge.from, [...(siblingGroups.get(edge.from) ?? []), edge]))
  // Pass 1: stable branch order prevents a local lane adjustment from swapping siblings.
  for (const group of [...siblingGroups.values()].filter((items) => items.length > 1).sort((left, right) => left[0].from.localeCompare(right[0].from))) {
    group.sort(edgeOrder).forEach((edge) => { edges = improveRoute(edge.id, nodes, edges) })
  }
  // Pass 2: at most two global sweeps avoid oscillation while resolving unrelated subtrees.
  for (let pass = 0; pass < 2; pass += 1) {
    const affected = new Set(detectRouteIssues(edges).flatMap((issue) => issue.edgeIds))
    if (!affected.size) break
    [...affected].sort().forEach((edgeId) => { edges = improveRoute(edgeId, nodes, edges) })
  }
  const regularById = new Map(edges.map((edge) => [edge.id, edge]))
  const finalized = sourceEdges.map((edge) => {
    const route = regularById.get(edge.id) ?? feedback.find((item) => item.id === edge.id)!
    return { ...route, labelPoint: route.label ? branchLabelPoint(route.routePoints ?? [], route.sourceAnchor) : undefined }
  })
  const after = detectRouteIssues(finalized)
  return {
    edges: finalized,
    metrics: {
      beforeCrossings: before.filter((issue) => issue.kind === 'CROSSING').length,
      afterCrossings: after.filter((issue) => issue.kind === 'CROSSING').length,
      beforeOverlaps: before.filter((issue) => issue.kind === 'OVERLAP').length,
      afterOverlaps: after.filter((issue) => issue.kind === 'OVERLAP').length,
      cleanupMs: performance.now() - startedAt,
    } satisfies RouteCleanupMetrics,
  }
}

function improveRoute(edgeId: string, nodes: FaultDraftGraphNode[], edges: FaultDraftGraphEdge[]) {
  const index = edges.findIndex((edge) => edge.id === edgeId)
  const edge = edges[index]
  if (!edge?.sourceAnchor || !edge.targetAnchor || !edge.routePoints?.length) return edges
  const candidates = candidateRoutes(edge)
  const currentScore = routeScore(edge, edges, nodes)
  let best = edge; let bestScore = currentScore
  candidates.forEach((routePoints) => {
    const candidate = { ...edge, routePoints }
    const score = routeScore(candidate, edges, nodes)
    if (score < bestScore) { best = candidate; bestScore = score }
  })
  if (best === edge) return edges
  return edges.map((item, itemIndex) => itemIndex === index ? best : item)
}

function candidateRoutes(edge: FaultDraftGraphEdge) {
  const source = edge.sourceAnchor!; const target = edge.targetAnchor!
  const existingLanes = horizontalLanes(edge.routePoints ?? [])
  const primaryLane = existingLanes[0] ?? (source.y + target.y) / 2
  const anchorLane = source.y + Math.max(30 + (source.order ?? 0) * 8, Math.min(90, (target.y - source.y) / 2))
  const lanes = uniqueNumbers([primaryLane, anchorLane, primaryLane - LANE_SPACING, primaryLane + LANE_SPACING, primaryLane - LANE_SPACING * 2, primaryLane + LANE_SPACING * 2])
    .filter((lane) => lane > source.y + 12 && lane < target.y - 12)
  return lanes.map((lane) => compact([source, { x: source.x, y: lane }, { x: target.x, y: lane }, target]))
}

function routeScore(candidate: FaultDraftGraphEdge, currentEdges: FaultDraftGraphEdge[], nodes: FaultDraftGraphNode[]) {
  if (intersectsForeignNode(candidate, nodes)) return Number.POSITIVE_INFINITY
  const edges = currentEdges.map((edge) => edge.id === candidate.id ? candidate : edge)
  const issues = detectRouteIssues(edges).filter((issue) => issue.edgeIds.includes(candidate.id))
  const crossings = issues.filter((issue) => issue.kind === 'CROSSING').length
  const overlap = issues.filter((issue) => issue.kind === 'OVERLAP').reduce((sum, issue) => sum + (issue.overlapLength ?? 0), 0)
  const points = candidate.routePoints ?? []
  const bends = Math.max(0, points.length - 2)
  const length = segments(points).reduce((sum, segment) => sum + distance(segment.from, segment.to), 0)
  return crossings * 1000 + overlap * 20 + bends * 5 + length * .01
}

function intersectsForeignNode(edge: FaultDraftGraphEdge, nodes: FaultDraftGraphNode[]) {
  return segments(edge.routePoints ?? []).some((segment) => nodes.some((node) => {
    if (node.id === edge.from || node.id === edge.to) return false
    const { width, height } = faultNodeGeometry(node.kind)
    const left = node.x - width / 2 - NODE_SAFETY_MARGIN; const right = node.x + width / 2 + NODE_SAFETY_MARGIN
    const top = node.y - height / 2 - NODE_SAFETY_MARGIN; const bottom = node.y + height / 2 + NODE_SAFETY_MARGIN
    if (segment.horizontal) return segment.from.y > top && segment.from.y < bottom && rangeOverlaps(segment.from.x, segment.to.x, left, right)
    if (segment.vertical) return segment.from.x > left && segment.from.x < right && rangeOverlaps(segment.from.y, segment.to.y, top, bottom)
    return false
  }))
}

function segments(points: Point[]): Segment[] {
  return points.slice(1).map((to, index) => ({ from: points[index], to, horizontal: points[index].y === to.y, vertical: points[index].x === to.x }))
    .filter((segment) => (segment.horizontal || segment.vertical) && (segment.from.x !== segment.to.x || segment.from.y !== segment.to.y))
}
function perpendicularIntersection(left: Segment, right: Segment) {
  const horizontal = left.horizontal ? left : right.horizontal ? right : undefined
  const vertical = left.vertical ? left : right.vertical ? right : undefined
  if (!horizontal || !vertical) return undefined
  return rangeContains(horizontal.from.x, horizontal.to.x, vertical.from.x) && rangeContains(vertical.from.y, vertical.to.y, horizontal.from.y)
    ? { x: vertical.from.x, y: horizontal.from.y } : undefined
}
function parallelOverlap(left: Segment, right: Segment) {
  if (left.horizontal && right.horizontal && left.from.y === right.from.y) return overlapLength(left.from.x, left.to.x, right.from.x, right.to.x)
  if (left.vertical && right.vertical && left.from.x === right.from.x) return overlapLength(left.from.y, left.to.y, right.from.y, right.to.y)
  return 0
}
function isAllowedEndpointContact(left: FaultDraftGraphEdge, right: FaultDraftGraphEdge, point: Point) {
  const sharedNode = left.from === right.from || left.from === right.to || left.to === right.from || left.to === right.to
  if (!sharedNode) return false
  return [left.sourceAnchor, left.targetAnchor, right.sourceAnchor, right.targetAnchor]
    .filter(hasPoint).some((anchor) => distance(anchor, point) <= ENDPOINT_SAFETY_RADIUS)
}
function isAllowedOverlap(left: FaultDraftGraphEdge, right: FaultDraftGraphEdge, first: Segment, second: Segment) {
  const sharedNode = left.from === right.from || left.from === right.to || left.to === right.from || left.to === right.to
  if (!sharedNode) return false
  return [left.sourceAnchor, left.targetAnchor, right.sourceAnchor, right.targetAnchor]
    .filter(hasPoint).some((anchor) => pointOnSegment(anchor, first) || pointOnSegment(anchor, second))
}
function uniqueIssues(issues: RouteIssue[]) {
  const seen = new Set<string>()
  return issues.filter((issue) => {
    const key = `${issue.kind}:${issue.edgeIds.join('|')}:${issue.point ? `${issue.point.x},${issue.point.y}` : issue.overlapLength}`
    if (seen.has(key)) return false
    seen.add(key); return true
  })
}
function horizontalLanes(points: Point[]) { return segments(points).filter((segment) => segment.horizontal).map((segment) => segment.from.y) }
function compact(points: Point[]) { return points.map(copyPoint).filter((point, index, all) => index === 0 || point.x !== all[index - 1].x || point.y !== all[index - 1].y) }
function uniqueNumbers(values: number[]) { return [...new Set(values.map((value) => Math.round(value * 100) / 100))] }
function rangeContains(left: number, right: number, value: number) { return value >= Math.min(left, right) && value <= Math.max(left, right) }
function rangeOverlaps(a: number, b: number, c: number, d: number) { return Math.min(Math.max(a, b), Math.max(c, d)) > Math.max(Math.min(a, b), Math.min(c, d)) }
function overlapLength(a: number, b: number, c: number, d: number) { return Math.max(0, Math.min(Math.max(a, b), Math.max(c, d)) - Math.max(Math.min(a, b), Math.min(c, d))) }
function pointOnSegment(point: Point, segment: Segment) { return segment.horizontal ? point.y === segment.from.y && rangeContains(segment.from.x, segment.to.x, point.x) : point.x === segment.from.x && rangeContains(segment.from.y, segment.to.y, point.y) }
function distance(left: Point, right: Point) { return Math.abs(left.x - right.x) + Math.abs(left.y - right.y) }
function copyPoint(point: Point): Point { return { x: point.x, y: point.y } }
function hasPoint<T extends Point>(point: T | undefined): point is T { return Boolean(point) }
function edgeOrder(left: FaultDraftGraphEdge, right: FaultDraftGraphEdge) { return (left.branchOrder ?? Number.MAX_SAFE_INTEGER) - (right.branchOrder ?? Number.MAX_SAFE_INTEGER) || left.id.localeCompare(right.id) }
