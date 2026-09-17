<script setup lang="ts">
import { computed } from 'vue'
import type { Evidence, FaultSemanticDraft } from '../types/fault'

type GraphNode = { id: string; kind: 'step' | 'end'; title: string; detail: string; evidence: Evidence[]; x: number; y: number; component: number; level: number }
type GraphEdge = { id: string; from: string; to: string; label: string; evidence: Evidence[]; transitionText: string | null; transitionEvidence: Evidence[]; fromNode: GraphNode; toNode: GraphNode; backEdge: boolean; backRoute: number }
type BareNode = Omit<GraphNode, 'x' | 'y' | 'component' | 'level'>

const props = defineProps<{ draft: FaultSemanticDraft }>()
const emit = defineEmits<{ highlight: [evidence: Evidence[]] }>()

const graph = computed(() => {
  const nodes = new Map<string, BareNode>()
  const bareEdges: Array<Omit<GraphEdge, 'fromNode' | 'toNode' | 'backEdge' | 'backRoute'>> = []

  for (const step of props.draft.steps) {
    nodes.set(step.id, {
      id: step.id,
      kind: 'step',
      title: step.sourceStepLabel ?? step.id,
      detail: [`稳定 ID：${step.id}`, step.subject?.text, step.action.text, step.decision.criterion ?? step.decision.question].filter(Boolean).join(' · '),
      evidence: [...(step.subject?.evidence ?? []), ...step.action.evidence, ...step.decision.evidence],
    })
  }
  for (const step of props.draft.steps) {
    step.branches.forEach((branch, branchIndex) => {
      const endId = `end:${step.id}:${branchIndex}`
      const targetId = branch.target.type === 'step' ? branch.target.stepId ?? '' : endId
      if (branch.target.type === 'end') {
        nodes.set(endId, { id: endId, kind: 'end', title: 'End', detail: branch.target.text ?? '依据原文结束', evidence: branch.evidence })
      }
      if (nodes.has(targetId)) {
        bareEdges.push({
          id: `edge-${step.id}-${branchIndex}-${branch.target.type}-${targetId}`,
          from: step.id,
          to: targetId,
          label: branch.condition ?? '条件待确认',
          evidence: branch.evidence,
          transitionText: branch.transitionAction?.text ?? null,
          transitionEvidence: branch.transitionAction?.evidence ?? [],
        })
      }
    })
  }

  const ids = [...nodes.keys()].sort()
  const successors = new Map(ids.map((id) => [id, [] as string[]]))
  for (const edge of bareEdges) successors.get(edge.from)?.push(edge.to)
  const components = stronglyConnectedComponents(ids, successors)
  const componentOf = new Map<string, number>()
  components.forEach((members, index) => members.forEach((id) => componentOf.set(id, index)))

  const componentSuccessors = new Map(components.map((_, index) => [index, new Set<number>()]))
  const componentIncoming = new Map(components.map((_, index) => [index, 0]))
  for (const edge of bareEdges) {
    const fromComponent = componentOf.get(edge.from)!
    const toComponent = componentOf.get(edge.to)!
    if (fromComponent !== toComponent && !componentSuccessors.get(fromComponent)!.has(toComponent)) {
      componentSuccessors.get(fromComponent)!.add(toComponent)
      componentIncoming.set(toComponent, (componentIncoming.get(toComponent) ?? 0) + 1)
    }
  }

  const componentLevel = new Map<number, number>()
  const remainingIncoming = new Map(componentIncoming)
  const ready = components.map((_, index) => index).filter((index) => remainingIncoming.get(index) === 0).sort((a, b) => componentKey(components[a]).localeCompare(componentKey(components[b])))
  ready.forEach((component) => componentLevel.set(component, 0))
  for (let cursor = 0; cursor < ready.length; cursor += 1) {
    const component = ready[cursor]
    const nextLevel = (componentLevel.get(component) ?? 0) + 1
    for (const next of componentSuccessors.get(component) ?? []) {
      componentLevel.set(next, Math.max(componentLevel.get(next) ?? 0, nextLevel))
      remainingIncoming.set(next, (remainingIncoming.get(next) ?? 1) - 1)
      if (remainingIncoming.get(next) === 0) ready.push(next)
    }
  }

  const layers = new Map<number, number[]>()
  components.forEach((_, component) => {
    const level = componentLevel.get(component) ?? 0
    layers.set(level, [...(layers.get(level) ?? []), component])
  })
  for (const componentIds of layers.values()) componentIds.sort((a, b) => componentKey(components[a]).localeCompare(componentKey(components[b])))

  const positionedNodes: GraphNode[] = []
  let maxRows = 1
  for (const [level, componentIds] of [...layers.entries()].sort(([a], [b]) => a - b)) {
    let row = 0
    for (const component of componentIds) {
      const members = [...components[component]].sort()
      members.forEach((id, memberIndex) => {
        const node = nodes.get(id)!
        positionedNodes.push({ ...node, component, level, x: 125 + level * 290, y: 82 + (row + memberIndex) * 142 })
      })
      row += Math.max(1, members.length) + 0.35
    }
    maxRows = Math.max(maxRows, Math.ceil(row))
  }
  const positions = new Map(positionedNodes.map((node) => [node.id, node]))
  let backRoute = 0
  const edges: GraphEdge[] = bareEdges.map((edge) => {
    const fromNode = positions.get(edge.from)!
    const toNode = positions.get(edge.to)!
    const backEdge = fromNode.component === toNode.component || toNode.level <= fromNode.level
    return { ...edge, fromNode, toNode, backEdge, backRoute: backEdge ? backRoute++ : -1 }
  })
  const maxLevel = Math.max(0, ...layers.keys())
  return {
    nodes: positionedNodes,
    edges,
    width: Math.max(660, (maxLevel + 1) * 290 + 110),
    height: Math.max(330, maxRows * 142 + 74, backRoute * 34 + 100),
  }
})

function componentKey(members: string[]) {
  return [...members].sort().join('\u0000')
}

function stronglyConnectedComponents(ids: string[], successors: Map<string, string[]>) {
  const index = new Map<string, number>()
  const lowLink = new Map<string, number>()
  const stack: string[] = []
  const onStack = new Set<string>()
  const components: string[][] = []
  let nextIndex = 0
  const visit = (id: string) => {
    index.set(id, nextIndex)
    lowLink.set(id, nextIndex++)
    stack.push(id)
    onStack.add(id)
    for (const next of successors.get(id) ?? []) {
      if (!index.has(next)) {
        visit(next)
        lowLink.set(id, Math.min(lowLink.get(id)!, lowLink.get(next)!))
      } else if (onStack.has(next)) {
        lowLink.set(id, Math.min(lowLink.get(id)!, index.get(next)!))
      }
    }
    if (lowLink.get(id) === index.get(id)) {
      const component: string[] = []
      let member = ''
      do {
        member = stack.pop()!
        onStack.delete(member)
        component.push(member)
      } while (member !== id)
      components.push(component)
    }
  }
  ids.forEach((id) => { if (!index.has(id)) visit(id) })
  return components
}

function path(edge: GraphEdge) {
  const startX = edge.fromNode.x + 94
  const startY = edge.fromNode.y
  const endX = edge.toNode.x - 94
  const endY = edge.toNode.y
  if (edge.backEdge) {
    const routeY = 28 + edge.backRoute * 30
    return `M ${startX} ${startY} C ${startX + 62} ${routeY}, ${endX - 62} ${routeY}, ${endX} ${endY}`
  }
  const bend = Math.max(46, (endX - startX) / 2)
  return `M ${startX} ${startY} C ${startX + bend} ${startY}, ${endX - bend} ${endY}, ${endX} ${endY}`
}

function labelY(edge: GraphEdge) {
  return edge.backEdge ? 22 + edge.backRoute * 30 : (edge.fromNode.y + edge.toNode.y) / 2 - 9
}
</script>

<template>
  <div class="semantic-graph-wrap">
    <div class="semantic-graph" :style="{ width: `${graph.width}px`, height: `${graph.height}px` }">
      <svg class="graph-lines" :width="graph.width" :height="graph.height" aria-hidden="true">
        <defs><marker id="arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M 0 0 L 10 5 L 0 10 z" fill="#5e8fce" /></marker></defs>
        <g v-for="edge in graph.edges" :key="edge.id" class="graph-edge" :class="{ 'graph-back-edge': edge.backEdge }" @click="emit('highlight', edge.evidence)">
          <path :d="path(edge)" marker-end="url(#arrow)" />
          <text :x="(edge.fromNode.x + edge.toNode.x) / 2" :y="labelY(edge)">{{ edge.label }}</text>
          <text v-if="edge.transitionText" class="transition-label" :x="(edge.fromNode.x + edge.toNode.x) / 2" :y="labelY(edge) + 16" @click.stop="emit('highlight', edge.transitionEvidence)">[{{ edge.transitionText }}]</text>
        </g>
      </svg>
      <button v-for="node in graph.nodes" :key="node.id" class="graph-node" :class="{ end: node.kind === 'end' }" type="button" :style="{ left: `${node.x - 94}px`, top: `${node.y - 43}px` }" @click="emit('highlight', node.evidence)">
        <strong>{{ node.title }}</strong><span>{{ node.detail }}</span>
      </button>
    </div>
  </div>
</template>
