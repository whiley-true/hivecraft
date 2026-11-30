<script setup lang="ts">
import { onMounted, ref } from "vue";

type Health = { status: string; database: string };

const health = ref<Health | null>(null);
const failed = ref(false);

onMounted(async () => {
  try {
    const response = await fetch("/api/health");
    if (!response.ok) throw new Error(String(response.status));
    health.value = await response.json();
  } catch {
    failed.value = true;
  }
});
</script>

<template>
  <main>
    <h1>HiveCraft</h1>
    <p v-if="failed">The API is not answering.</p>
    <p v-else-if="!health">Checking the API…</p>
    <ul v-else>
      <li>API: {{ health.status }}</li>
      <li>Database: {{ health.database }}</li>
    </ul>
  </main>
</template>
