<script setup>
import { useData } from 'vitepress'
import { versions, switchVersion } from './versions.js'

const { theme } = useData()
const current = import.meta.env.BASE_URL.slice('/command-kit/'.length)
</script>

<template>
  <select v-if="versions" aria-label="Documentation version" :value="current"
          @change="switchVersion($event.target.value)">
    <option value="">{{ versions.stable ? versions.stable + ' · Stable' : 'Latest guide' }}</option>
    <option value="dev/">{{ versions.development }} · Dev</option>
    <option v-for="version in versions.releases" :key="version" :value="version + '/'">
      {{ version }}
    </option>
  </select>
  <span v-else>{{ theme.docsVersion }}</span>
</template>

<style scoped>
select, span {
  align-self: center;
  font-size: 13px;
  margin: 0 10px;
  color: var(--vp-c-brand-1);
}
select {
  appearance: auto;
  background: var(--vp-c-bg);
  cursor: pointer;
  max-width: 180px;
  padding: 6px;
}
</style>
