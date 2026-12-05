<script setup lang="ts">
// The Social page: a place for players of every team to talk. Nothing is built yet: the page holds its
// place in the sidebar, above Events, and says so.
</script>

<template>
  <main class="page">
    <header class="page-head">
      <h1>Social</h1>
      <p>A place for the players of every team.</p>
    </header>
    <section class="card soon">
      <span class="mark" aria-hidden="true">✉</span>
      <h2>Coming later</h2>
      <p>Social is not built yet. Until it is, a team speaks to everyone with a declaration on the <RouterLink to="/events">Events</RouterLink> page.</p>
    </section>
  </main>
</template>

<style scoped>
.soon {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 320px;
  text-align: center;
  border-style: dashed;
}
.soon .mark {
  font-size: 40px;
  color: var(--muted);
}
.soon h2 {
  margin: 0;
}
.soon p {
  margin: 0;
  max-width: 460px;
  color: var(--muted);
}
</style>
