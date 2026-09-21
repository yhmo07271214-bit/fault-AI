import assert from 'node:assert/strict'
import test from 'node:test'
import { classifyFaultGraphTopology } from '../src/graph/faultGraphTopology'
import { branchLabelPoint, feedbackVisualRoute } from '../src/graph/faultGraphVisualRouter'
import { layoutFaultGraphWithElk } from '../src/graph/faultGraphElkLayout'
import type { FaultDraftGraphEdge, FaultDraftGraphNode } from '../src/graph/faultDraftGraphMapper'

function node(id: string, stepId: string, x = 200, y = 200): FaultDraftGraphNode {
  return { id, kind: 'question', title: 'Question', detail: stepId, belongToStepId: stepId, sourceRefs: [], reviewStatus: 'READY', reviewIssues: [], x, y, level: 0, component: 0 }
}
function edge(id: string, from: string, to: string, order = 0): FaultDraftGraphEdge {
  return { id, kind: 'branch', from, to, label: id, sourceCondition: id, sourceRefs: [], reviewStatus: 'READY', reviewIssues: [], backEdge: false, backRoute: -1, branchOrder: order }
}
function feedbackIds(nodes: FaultDraftGraphNode[], edges: FaultDraftGraphEdge[]) { return [...classifyFaultGraphTopology(nodes, edges, 'A').feedbackEdgeIds].sort() }

test('DFS marks exactly one closing edge in a three-step cycle', () => {
  const nodes = ['A', 'B', 'C'].map((id) => node(`Q::${id}`, id))
  const edges = [edge('AB', 'Q::A', 'Q::B'), edge('BC', 'Q::B', 'Q::C'), edge('CA', 'Q::C', 'Q::A')]
  assert.deepEqual(feedbackIds(nodes, edges), ['CA'])
})

test('fan-in and diamond joins are not feedback', () => {
  const nodes = ['A', 'B', 'C', 'D'].map((id) => node(`Q::${id}`, id))
  assert.deepEqual(feedbackIds(nodes, [edge('AC', 'Q::A', 'Q::C'), edge('BC', 'Q::B', 'Q::C')]), [])
  assert.deepEqual(feedbackIds(nodes, [edge('AB', 'Q::A', 'Q::B'), edge('AC', 'Q::A', 'Q::C', 1), edge('BD', 'Q::B', 'Q::D'), edge('CD', 'Q::C', 'Q::D')]), [])
})

test('a loop with an outgoing branch has one feedback edge only', () => {
  const nodes = ['A', 'B', 'C', 'D'].map((id) => node(`Q::${id}`, id))
  const edges = [edge('AB', 'Q::A', 'Q::B'), edge('BC', 'Q::B', 'Q::C'), edge('CA', 'Q::C', 'Q::A'), edge('CD', 'Q::C', 'Q::D', 1)]
  assert.deepEqual(feedbackIds(nodes, edges), ['CA'])
})

test('feedback lanes are outside live node bounds and never share a lane', () => {
  const nodes = [node('Q::A', 'A', 200, 100), node('Q::B', 'B', 220, 400), node('Q::C', 'C', 240, 700)]
  const edges = [edge('BA', 'Q::B', 'Q::A'), edge('CA', 'Q::C', 'Q::A', 1)].map((item, index) => ({ ...item, backEdge: true, backRoute: index }))
  const routes = edges.map((item) => feedbackVisualRoute(item, nodes, edges))
  const lanes = routes.map((points) => points[2].x)
  assert.ok(lanes.every((x) => x < 116 || x > 324))
  assert.notEqual(lanes[0], lanes[1])
})

test('branch labels stay near the source departure for long and vertical routes', () => {
  assert.deepEqual(branchLabelPoint([{ x: 0, y: 0 }, { x: 0, y: 24 }, { x: 300, y: 24 }]), { x: 48, y: 24 })
  assert.deepEqual(branchLabelPoint([{ x: 20, y: 30 }, { x: 20, y: 180 }]), { x: 48, y: 60 })
})

test('ELK keeps the cycle skeleton readable and routes its closing edge outside nodes', async () => {
  const nodes = [node('Q::A', 'A'), node('Q::B', 'B'), node('Q::C', 'C')]
  const edges = [edge('AB', 'Q::A', 'Q::B'), edge('BC', 'Q::B', 'Q::C'), edge('CA', 'Q::C', 'Q::A')]
  const result = await layoutFaultGraphWithElk({ nodes, edges, width: 680, height: 340, reviewIssueCount: 0 }, 'A')
  assert.deepEqual(result.graph.edges.filter((item) => item.backEdge).map((item) => item.id), ['CA'])
  const feedback = result.graph.edges.find((item) => item.id === 'CA')!
  const minNodeX = Math.min(...result.graph.nodes.map((item) => item.x - 84))
  const maxNodeX = Math.max(...result.graph.nodes.map((item) => item.x + 84))
  assert.ok((feedback.routePoints ?? []).some((point) => point.x < minNodeX || point.x > maxNodeX))
  result.graph.edges.filter((item) => !item.backEdge).forEach((item) => assert.equal(crossesForeignNode(item, result.graph.nodes), false))
})

function crossesForeignNode(edge: FaultDraftGraphEdge, nodes: FaultDraftGraphNode[]) {
  const points = edge.routePoints ?? []
  return points.slice(1).some((to, index) => nodes.some((item) => {
    if (item.id === edge.from || item.id === edge.to) return false
    const from = points[index]; const left = item.x - 84; const right = item.x + 84; const top = item.y - 36; const bottom = item.y + 36
    return from.y === to.y ? from.y > top && from.y < bottom && overlap(from.x, to.x, left, right) : from.x === to.x && from.x > left && from.x < right && overlap(from.y, to.y, top, bottom)
  }))
}
function overlap(a: number, b: number, c: number, d: number) { return Math.min(Math.max(a, b), Math.max(c, d)) > Math.max(Math.min(a, b), Math.min(c, d)) }
