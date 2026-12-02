<template>
  <header>
    <strong>HiveCraft</strong>
    <nav>
      <RouterLink to="/">Home</RouterLink>
      <RouterLink to="/setup">Set up game</RouterLink>
      <RouterLink to="/wiki">Wiki</RouterLink>
    </nav>
  </header>
  <RouterView />
</template>

<style>
body {
  margin: 0;
  font-family: system-ui, sans-serif;
  line-height: 1.5;
}
header {
  display: flex;
  gap: 2rem;
  align-items: baseline;
  padding: 0.75rem 1.5rem;
  border-bottom: 1px solid #ddd;
}
header nav {
  display: flex;
  gap: 1rem;
}
header a.router-link-active {
  font-weight: 600;
}
main {
  max-width: 60rem;
  margin: 2rem auto;
  padding: 0 1.5rem;
}
</style>
