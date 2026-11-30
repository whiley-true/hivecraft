<script setup lang="ts">
// The wiki: the list of pages on the left, one page on the right. The pages are the Markdown files in the
// repo's wiki/ folder, fetched from the API and rendered here. /wiki shows index.md.
import MarkdownIt from "markdown-it";
import { computed, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";

type PageInfo = { slug: string; title: string; category: string; order: number };
type Page = PageInfo & { markdown: string };

const route = useRoute();
const router = useRouter();
// html: false, so HTML written in a page is shown as text and never run
const markdown = new MarkdownIt({ html: false, linkify: true });

// A page names its pictures as "images/<file>", their place in the wiki folder (and what the website's
// builder expects). Here they come from the API instead.
const renderImage = markdown.renderer.rules.image!;
markdown.renderer.rules.image = (tokens, index, options, env, self) => {
  const file = String(tokens[index].attrGet("src") ?? "").match(/^(?:\.\/)?images\/([^/]+)$/);
  if (file) tokens[index].attrSet("src", `/api/wiki/images/${file[1]}`);
  return renderImage(tokens, index, options, env, self);
};

const pages = ref<PageInfo[]>([]);
const page = ref<Page | null>(null);
const problem = ref("");

const slug = computed(() => String(route.params.slug ?? "index"));

// the pages grouped under their category, uncategorised first, in the order the API gave them
const groups = computed(() => {
  const found = new Map<string, PageInfo[]>();
  for (const info of pages.value) {
    if (!found.has(info.category)) found.set(info.category, []);
    found.get(info.category)!.push(info);
  }
  return [...found].sort(([a], [b]) => (a === "" ? -1 : b === "" ? 1 : 0));
});

const html = computed(() => (page.value ? markdown.render(page.value.markdown) : ""));

async function loadList() {
  const response = await fetch("/api/wiki");
  if (response.ok) pages.value = await response.json();
}

async function loadPage(name: string) {
  problem.value = "";
  try {
    const response = await fetch(`/api/wiki/${encodeURIComponent(name)}`);
    if (response.status === 404) {
      page.value = null;
      problem.value = "There is no wiki page with that name.";
      return;
    }
    if (!response.ok) throw new Error(String(response.status));
    page.value = await response.json();
    document.title = `${page.value!.title} - HiveCraft`;
  } catch {
    page.value = null;
    problem.value = "The wiki could not be loaded.";
  }
}

// Pages link to each other by file name ("iron-farm.md"), which is what the website's builder expects
// too. Here such a link becomes a move to /wiki/iron-farm instead of a request for the file.
function followLink(event: MouseEvent) {
  const link = (event.target as HTMLElement).closest("a");
  const match = link?.getAttribute("href")?.match(/^(?:\.\/)?([a-z0-9-]+)\.md(#.*)?$/);
  if (!match) return;
  event.preventDefault();
  router.push({ path: match[1] === "index" ? "/wiki" : `/wiki/${match[1]}`, hash: match[2] ?? "" });
}

loadList();
watch(slug, loadPage, { immediate: true });
</script>

<template>
  <main class="wiki">
    <nav aria-label="Wiki pages">
      <template v-for="[category, entries] in groups" :key="category">
        <h2 v-if="category">{{ category }}</h2>
        <ul>
          <li v-for="entry in entries" :key="entry.slug">
            <RouterLink :to="entry.slug === 'index' ? '/wiki' : `/wiki/${entry.slug}`">{{ entry.title }}</RouterLink>
          </li>
        </ul>
      </template>
    </nav>
    <!-- markdown-it escapes any HTML in the page (html: false), so its output is safe to place here -->
    <article v-if="page" v-html="html" @click="followLink"></article>
    <article v-else-if="problem">
      <p>{{ problem }}</p>
      <p><RouterLink to="/wiki">Back to the wiki's front page</RouterLink></p>
    </article>
  </main>
</template>

<style scoped>
.wiki {
  display: grid;
  grid-template-columns: 14rem 1fr;
  gap: 2rem;
  align-items: start;
}
nav h2 {
  margin: 1rem 0 0.25rem;
  font-size: 0.8rem;
  text-transform: uppercase;
  color: #666;
}
nav ul {
  margin: 0;
  padding: 0;
  list-style: none;
}
nav a.router-link-exact-active {
  font-weight: 600;
}
article {
  min-width: 0;
}
article :deep(h1) {
  margin-top: 0;
}
article :deep(img) {
  max-width: 100%;
  height: auto;
}
article :deep(pre) {
  padding: 0.75rem;
  overflow-x: auto;
  background: #f4f4f4;
}
article :deep(table) {
  border-collapse: collapse;
}
article :deep(th),
article :deep(td) {
  padding: 0.3rem 0.6rem;
  border: 1px solid #ddd;
  text-align: left;
}
@media (max-width: 40rem) {
  .wiki {
    grid-template-columns: 1fr;
  }
}
</style>
