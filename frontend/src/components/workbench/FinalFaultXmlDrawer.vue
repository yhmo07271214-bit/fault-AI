<script setup lang="ts">
import { computed, ref } from 'vue'
import type { FaultXmlCompileResponse } from '../../types/fault'

const props = defineProps<{ open: boolean; result: FaultXmlCompileResponse | null; sourceFileName: string | null }>()
const emit = defineEmits<{ close: [] }>()
const copied = ref(false)
const xml = computed(() => props.result?.xml ?? '')
const downloadName = computed(() => `${(props.sourceFileName ?? 'fault').replace(/\.docx$/i, '')}-isolationMainProcedure.xml`)

async function copyXml() {
  if (!xml.value) return
  await navigator.clipboard.writeText(xml.value)
  copied.value = true
  window.setTimeout(() => { copied.value = false }, 1800)
}
function downloadXml() {
  if (!xml.value) return
  const url = URL.createObjectURL(new Blob([xml.value], { type: 'application/xml;charset=utf-8' }))
  const link = document.createElement('a'); link.href = url; link.download = downloadName.value; link.click(); URL.revokeObjectURL(url)
}
</script>

<template>
  <Teleport to="body">
    <div v-if="open" class="xml-drawer-backdrop" @click.self="emit('close')">
      <aside class="xml-drawer" aria-label="最终 Fault XML" role="dialog" aria-modal="true">
        <header><div><h2>最终 Fault XML</h2><p><span class="xml-generated-badge">已生成</span> isolationMainProcedure</p></div><button type="button" aria-label="关闭最终 XML" @click="emit('close')">×</button></header>
        <pre>{{ xml }}</pre>
        <footer><span>{{ downloadName }}</span><div><button type="button" @click="copyXml">{{ copied ? '已复制' : '复制' }}</button><button class="primary" type="button" @click="downloadXml">下载 XML</button></div></footer>
      </aside>
    </div>
  </Teleport>
</template>
