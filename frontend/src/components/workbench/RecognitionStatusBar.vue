<script setup lang="ts">
type RecognitionState = 'IDLE' | 'PARSING' | 'READY_TO_RECOGNIZE' | 'RECOGNIZING' | 'COMPLETED' | 'FAILED'

defineProps<{
  state: RecognitionState
  message: string
  elapsedSeconds?: number
}>()

function stateLabel(state: RecognitionState) {
  return {
    IDLE: '等待资料',
    PARSING: '正在解析',
    READY_TO_RECOGNIZE: '已解析',
    RECOGNIZING: '正在识别',
    COMPLETED: '识别完成',
    FAILED: '操作失败',
  }[state]
}
</script>

<template>
  <div class="recognition-status" :class="`is-${state.toLowerCase()}`" role="status" aria-live="polite">
    <span v-if="state === 'PARSING' || state === 'RECOGNIZING'" class="status-spinner" aria-hidden="true" />
    <span class="status-label">{{ stateLabel(state) }}</span>
    <span class="status-message">{{ message }}</span>
    <span v-if="state === 'RECOGNIZING'" class="status-elapsed">已用时 {{ elapsedSeconds ?? 0 }}s</span>
  </div>
</template>
