<script setup>
import { useData } from 'vitepress'
import { versions, switchVersion } from './versions.js'

const { theme } = useData()
</script>

<template>
  <aside v-if="theme.docsVersion.endsWith('-SNAPSHOT') || (versions?.stable && versions.stable !== theme.docsVersion)">
    <template v-if="theme.docsVersion.endsWith('-SNAPSHOT')">Development guide · {{ theme.docsVersion }}. Features may change.</template>
    <template v-else>Archived guide · {{ theme.docsVersion }}.</template>
    <button v-if="versions?.stable" @click="switchVersion('')">View stable {{ versions.stable }}</button>
  </aside>
</template>

<style scoped>
aside {
  background: var(--vp-c-warning-soft);
  color: var(--vp-c-warning-1);
  padding: 10px 16px;
  font-size: 14px;
  text-align: center;
}
button {
  margin-left: 6px;
  text-decoration: underline;
}
</style>
