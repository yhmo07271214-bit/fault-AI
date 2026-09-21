<script setup lang="ts">
import type { FaultComponentKind } from '../../editor/faultEditorStructure'

const emit = defineEmits<{ dragStart: [kind: FaultComponentKind] }>()
function start(event: DragEvent, kind: FaultComponentKind) {
  event.dataTransfer?.setData('application/x-fault-component', kind)
  if (event.dataTransfer) event.dataTransfer.effectAllowed = 'copy'
  emit('dragStart', kind)
}
</script>

<template>
  <aside class="fault-component-palette" aria-label="校正组件">
    <strong>校正组件</strong><span>拖入画布</span>
    <button v-for="item in ([['action', 'Action'], ['question', 'Question'], ['end', 'End']] as const)" :key="item[0]" type="button" draggable="true" @dragstart="start($event, item[0])">{{ item[1] }}</button>
  </aside>
</template>

<style>
.fault-component-palette { display: grid; align-content: start; gap: 7px; min-width: 86px; padding: 10px; border: 1px solid #bfdbfe; border-radius: 8px; background: #f8fbff; font-size: .76rem; }
.fault-component-palette > strong { color: #1e3a8a; }.fault-component-palette > span { color: #64748b; font-size: .7rem; }
.fault-component-palette button { padding: 7px; color: #1d4ed8; border: 1px solid #93c5fd; border-radius: 5px; background: #fff; cursor: grab; font: inherit; font-weight: 700; }.fault-component-palette button:active { cursor: grabbing; }
</style>
