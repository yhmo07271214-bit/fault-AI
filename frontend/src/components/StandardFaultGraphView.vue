<script setup lang="ts">
import { computed, ref } from 'vue'
import { mapFaultDraftToGraph, type FaultDraftGraphEdge, type FaultDraftGraphNode } from '../graph/faultDraftGraphMapper'
import { aggregateReviewTasks } from '../review/reviewTaskAggregator'
import type { Evidence, FaultIsolationDraft } from '../types/fault'
import type { FaultGraphSelection } from './workbench/faultSelection'

const props = defineProps<{ draft: FaultIsolationDraft }>()
const emit = defineEmits<{ highlight: [evidence: Evidence[]]; selectionChange: [selection: FaultGraphSelection] }>()
const graph = computed(() => mapFaultDraftToGraph(props.draft))
const reviewTasks = computed(() => aggregateReviewTasks(props.draft))
const selected = ref<FaultGraphSelection | null>(null)

function selectNode(node: FaultDraftGraphNode) {
  selected.value = { type: 'node', value: node }
  emit('highlight', node.sourceRefs)
  emit('selectionChange', selected.value)
}
function selectEdge(edge: FaultDraftGraphEdge) {
  selected.value = { type: 'edge', value: edge }
  emit('highlight', edge.sourceRefs)
  emit('selectionChange', selected.value)
}
function path(edge: FaultDraftGraphEdge) {
  const from = graph.value.nodes.find((node) => node.id === edge.from)!
  const to = graph.value.nodes.find((node) => node.id === edge.to)!
  const startX = from.x; const startY = from.y + 47; const endX = to.x; const endY = to.y - 47
  if (edge.backEdge) {
    const routeX = 34 + edge.backRoute * 32
    return `M ${startX} ${startY} C ${routeX} ${startY + 48}, ${routeX} ${endY - 48}, ${endX} ${endY}`
  }
  const bend = Math.max(36, (endY - startY) / 2)
  return `M ${startX} ${startY} C ${startX} ${startY + bend}, ${endX} ${endY - bend}, ${endX} ${endY}`
}
function labelPosition(edge: FaultDraftGraphEdge) {
  const from = graph.value.nodes.find((node) => node.id === edge.from)!
  const to = graph.value.nodes.find((node) => node.id === edge.to)!
  return edge.backEdge ? { x: 44 + edge.backRoute * 32, y: (from.y + to.y) / 2 } : { x: (from.x + to.x) / 2 + 8, y: (from.y + to.y) / 2 }
}
</script>

<template>
  <section class="standard-fault-view">
    <p class="fault-summary">标准 Fault 流程已生成 · <strong>{{ draft.status }}</strong><span>Steps: {{ draft.isolationSteps.length }} · Ends: {{ draft.procedureEnds.length }} · 待复核: {{ reviewTasks.length }}</span></p>
    <div class="fault-graph-wrap">
        <div class="fault-graph" :style="{ width: `${graph.width}px`, height: `${graph.height}px` }">
          <svg class="graph-lines" :width="graph.width" :height="graph.height" aria-hidden="true">
            <defs><marker id="fault-draft-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M 0 0 L 10 5 L 0 10 z" fill="#64748b" /></marker></defs>
            <g v-for="edge in graph.edges" :key="edge.id" class="fault-graph-edge" :class="{ review: edge.reviewStatus === 'REVIEW_REQUIRED', back: edge.backEdge }" @click="selectEdge(edge)">
              <path :d="path(edge)" marker-end="url(#fault-draft-arrow)" />
              <text v-if="edge.label" :x="labelPosition(edge).x" :y="labelPosition(edge).y">{{ edge.label }}{{ edge.reviewStatus === 'REVIEW_REQUIRED' ? ' ⚠' : '' }}</text>
            </g>
          </svg>
          <button v-for="node in graph.nodes" :key="node.id" class="fault-graph-node" :class="[node.kind, { review: node.reviewStatus === 'REVIEW_REQUIRED', selected: selected?.type === 'node' && selected.value.id === node.id }]" type="button" :style="{ left: `${node.x - 94}px`, top: `${node.y - 45}px` }" @click="selectNode(node)">
            <strong>{{ node.title }}<em v-if="node.reviewStatus === 'REVIEW_REQUIRED'">⚠</em></strong>
            <span>{{ node.detail }}</span>
          </button>
        </div>
    </div>
  </section>
</template>
