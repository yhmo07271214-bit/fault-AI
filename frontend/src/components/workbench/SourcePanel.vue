<script setup lang="ts">
import ParsedDocumentContent from '../ParsedDocumentContent.vue'
import type { ParsedDocument } from '../../types/fault'

defineProps<{ document: ParsedDocument | null; highlightedCellIds: string[] }>()
const emit = defineEmits<{ clearHighlights: [] }>()
</script>

<template>
  <section class="workspace-panel source-workspace-panel" aria-label="原始资料">
    <header class="panel-heading">
      <div><h2>原始资料</h2></div>
      <span v-if="document" class="panel-meta">{{ document.tableCount }} 张表格</span>
    </header>
    <div v-if="document" class="source-scroll-area">
      <ParsedDocumentContent :document="document" :highlighted-cell-ids="highlightedCellIds" />
    </div>
    <div v-else class="empty-state source-empty-state"><span class="empty-mark" aria-hidden="true">▤</span><p>上传 Word 或表格后，在这里查看原始资料。</p></div>
    <button v-if="highlightedCellIds.length" class="clear-highlight" type="button" @click="emit('clearHighlights')">清除高亮</button>
  </section>
</template>
