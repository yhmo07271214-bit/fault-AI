<script setup lang="ts">
import { computed } from 'vue'
import type { CanonicalFaultFlow, Evidence } from '../types/fault'

type Node = { id: string; kind: 'step' | 'end'; title: string; detail: string; derived: boolean; evidence: Evidence[]; x: number; y: number }
type Edge = { id: string; from: Node; to: Node; label: string; evidence: Evidence[] }

const props = defineProps<{ flow: CanonicalFaultFlow }>()
const emit = defineEmits<{ highlight: [evidence: Evidence[]] }>()

const graph = computed(() => {
  const nodes: Node[] = [
    ...props.flow.steps.map((step, index) => ({ id: step.id, kind: 'step' as const, title: step.id, detail: step.action.text, derived: step.derived, evidence: step.sourceRefs, x: 130 + (index % 3) * 260, y: 82 + Math.floor(index / 3) * 156 })),
    ...props.flow.ends.map((end, index) => ({ id: end.id, kind: 'end' as const, title: 'End', detail: end.actionText, derived: false, evidence: end.sourceRefs, x: 130 + ((props.flow.steps.length + index) % 3) * 260, y: 82 + Math.floor((props.flow.steps.length + index) / 3) * 156 })),
  ]
  const byId = new Map(nodes.map((node) => [node.id, node]))
  const edges: Edge[] = props.flow.steps.flatMap((step) => step.branches.map((branch) => ({
    id: branch.id, from: byId.get(step.id)!, to: branch.target.id ? byId.get(branch.target.id) : undefined, label: branch.condition || '待确认', evidence: branch.sourceRefs,
  })).filter((edge): edge is Edge => Boolean(edge.to)))
  return { nodes, edges, width: Math.max(700, Math.min(3, Math.max(nodes.length, 1)) * 260 + 100), height: Math.max(330, Math.ceil(nodes.length / 3) * 156 + 70) }
})

function path(edge: Edge) {
  const startX = edge.from.x + 94; const startY = edge.from.y
  const endX = edge.to.x - 94; const endY = edge.to.y
  const bend = endX >= startX ? Math.max(40, (endX - startX) / 2) : 90
  return `M ${startX} ${startY} C ${startX + bend} ${startY - 28}, ${endX - bend} ${endY - 28}, ${endX} ${endY}`
}
</script>

<template>
  <div class="semantic-graph-wrap">
    <div class="semantic-graph canonical-graph" :style="{ width: `${graph.width}px`, height: `${graph.height}px` }">
      <svg class="graph-lines" :width="graph.width" :height="graph.height" aria-hidden="true">
        <defs><marker id="canonical-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M 0 0 L 10 5 L 0 10 z" fill="#71b7a0" /></marker></defs>
        <g v-for="edge in graph.edges" :key="edge.id" class="graph-edge canonical-edge" @click="emit('highlight', edge.evidence)"><path :d="path(edge)" marker-end="url(#canonical-arrow)" /><text :x="(edge.from.x + edge.to.x) / 2" :y="(edge.from.y + edge.to.y) / 2 - 8">{{ edge.label }}</text></g>
      </svg>
      <button v-for="node in graph.nodes" :key="node.id" class="graph-node" :class="{ end: node.kind === 'end', derived: node.derived }" type="button" :style="{ left: `${node.x - 94}px`, top: `${node.y - 43}px` }" @click="emit('highlight', node.evidence)"><strong>{{ node.derived ? 'Derived · ' : '' }}{{ node.title }}</strong><span>{{ node.detail }}</span></button>
    </div>
  </div>
</template>
