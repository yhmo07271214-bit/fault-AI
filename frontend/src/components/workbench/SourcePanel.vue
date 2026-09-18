<script setup lang="ts">
import ParsedDocumentContent from '../ParsedDocumentContent.vue'
import ImageSourceViewer from '../source/ImageSourceViewer.vue'
import type { ParsedDocument, VisionSourceRegion } from '../../types/fault'

defineProps<{ document: ParsedDocument | null; highlightedCellIds: string[]; imageUrl: string | null; highlightedRegions: VisionSourceRegion[]; focusRegion: VisionSourceRegion | null }>()
const emit = defineEmits<{ clearHighlights: [] }>()
</script>

<template>
  <section class="workspace-panel source-workspace-panel" aria-label="原始资料">
    <header class="panel-heading">
      <div><h2>原始资料</h2></div>
      <span v-if="document" class="panel-meta">{{ document.tableCount }} 张表格</span><span v-else-if="imageUrl" class="panel-meta">图片原图</span>
    </header>
    <div v-if="document" class="source-scroll-area">
      <ParsedDocumentContent :document="document" :highlighted-cell-ids="highlightedCellIds" />
    </div>
    <ImageSourceViewer v-else :image-url="imageUrl" :highlight-regions="highlightedRegions" :focus-region="focusRegion" />
    <button v-if="highlightedCellIds.length || highlightedRegions.length" class="clear-highlight" type="button" @click="emit('clearHighlights')">清除高亮</button>
  </section>
</template>
