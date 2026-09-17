<script setup lang="ts">
defineProps<{ title: string; description: string }>()
</script>

<template>
  <section class="panel" :aria-label="title">
    <h2>{{ title }}</h2>
    <div class="empty-state">
      <span class="empty-mark" aria-hidden="true">◇</span>
      <p>{{ description }}</p>
    </div>
  </section>
</template>
