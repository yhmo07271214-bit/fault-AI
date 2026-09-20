<script setup lang="ts">
import { computed, ref } from 'vue'
import type { VisionSourceRegion } from '../../types/fault'

const props = defineProps<{ imageUrl: string | null; highlightRegions: VisionSourceRegion[]; focusRegion: VisionSourceRegion | null }>()
const scale = ref(1); const offset = ref({ x: 0, y: 0 }); const dragging = ref(false); const dragStart = ref({ x: 0, y: 0 })
// The stage is anchored at the viewport centre; move it back by half of its own size before applying pan/zoom.
const imageStyle = computed(() => ({ transform: `translate(calc(-50% + ${offset.value.x}px), calc(-50% + ${offset.value.y}px)) scale(${scale.value})` }))
function fit() { scale.value = 1; offset.value = { x: 0, y: 0 } }
function actualSize() { scale.value = 1; offset.value = { x: 0, y: 0 } }
function zoom(delta: number) { scale.value = Math.min(4, Math.max(.25, +(scale.value + delta).toFixed(2))) }
function pointerDown(event: PointerEvent) { dragging.value = true; dragStart.value = { x: event.clientX - offset.value.x, y: event.clientY - offset.value.y }; (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId) }
function pointerMove(event: PointerEvent) { if (dragging.value) offset.value = { x: event.clientX - dragStart.value.x, y: event.clientY - dragStart.value.y } }
function pointerUp() { dragging.value = false }
</script>

<template>
  <div v-if="imageUrl" class="image-source-viewer">
    <div class="image-viewer-controls"><button type="button" @click="fit">适应窗口</button><button type="button" @click="actualSize">实际大小</button><button type="button" @click="zoom(.2)">放大</button><button type="button" @click="zoom(-.2)">缩小</button><span>{{ Math.round(scale * 100) }}%</span></div>
    <div class="image-viewer-viewport" @pointerdown="pointerDown" @pointermove="pointerMove" @pointerup="pointerUp" @pointercancel="pointerUp">
      <div class="image-viewer-stage" :style="imageStyle">
        <img :src="imageUrl" alt="上传的故障流程图原图" draggable="false" @load="focusRegion && (scale = Math.max(scale, 1.35))" />
        <i v-for="region in highlightRegions" :key="region.id" class="image-region-highlight" :class="{ focused: focusRegion?.id === region.id }" :style="{ left: `${region.x * 100}%`, top: `${region.y * 100}%`, width: `${region.width * 100}%`, height: `${region.height * 100}%` }"><span>{{ region.sourceText || region.id }}</span></i>
      </div>
    </div>
  </div>
  <div v-else class="empty-state source-empty-state"><span class="empty-mark" aria-hidden="true">▧</span><p>上传清晰的 PNG、JPG、JPEG 或 WEBP 流程图后，在这里查看原图与证据区域。</p></div>
</template>
