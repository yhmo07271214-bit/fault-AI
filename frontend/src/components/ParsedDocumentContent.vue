<script setup lang="ts">
import { computed, ref } from 'vue'
import type { ParsedDocument, TableCell } from '../types/fault'

const props = defineProps<{ document: ParsedDocument }>()
const selectedCell = ref<TableCell | null>(null)
const selectedTableIndex = computed(() => {
  if (!selectedCell.value) return '-'
  const table = props.document.blocks.find((block) =>
    block.type === 'table' && block.rows.some((row) => row.cells.some((cell) => cell.cellId === selectedCell.value?.cellId)),
  )
  return table?.type === 'table' ? table.tableIndex : '-'
})
</script>

<template>
  <div class="parsed-document">
    <div v-for="block in document.blocks" :key="block.blockId" class="content-block">
      <p v-if="block.type === 'paragraph'" class="source-paragraph">{{ block.text }}</p>
      <div v-else class="source-table-wrap">
        <table class="source-table" :aria-label="`原始表格 ${block.tableIndex + 1}`">
          <tbody>
            <tr v-for="row in block.rows" :key="row.rowIndex">
              <td
                v-for="cell in row.cells"
                :key="cell.cellId"
                :rowspan="cell.rowSpan"
                :colspan="cell.colSpan"
                :class="{ selected: selectedCell?.cellId === cell.cellId }"
                tabindex="0"
                @click="selectedCell = cell"
                @keydown.enter="selectedCell = cell"
              >{{ cell.text }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
    <aside v-if="selectedCell" class="source-inspector" aria-live="polite">
      <span>Table: {{ selectedTableIndex }}</span>
      <span>Row: {{ selectedCell.rowIndex }}</span>
      <span>Column: {{ selectedCell.columnIndex }}</span>
      <span>Cell ID: {{ selectedCell.cellId }}</span>
    </aside>
  </div>
</template>
