<script setup lang="ts">
// One page of the wiki. The pages are the Markdown files in the repo's wiki/ folder, fetched from the API
// and rendered here; /wiki shows index.md. The list of pages is in the sidebar (App.vue).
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

const page = ref<Page | null>(null);
const problem = ref("");

const slug = computed(() => String(route.params.slug ?? "index"));

const html = computed(() => (page.value ? markdown.render(page.value.markdown) : ""));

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

watch(slug, loadPage, { immediate: true });
</script>

<template>
  <main class="page">
    <!-- markdown-it escapes any HTML in the page (html: false), so its output is safe to place here -->
    <article v-if="page" class="card" v-html="html" @click="followLink"></article>
    <article v-else-if="problem" class="card">
      <p>{{ problem }}</p>
      <p><RouterLink to="/wiki">Back to the wiki's front page</RouterLink></p>
    </article>
  </main>
</template>

<style scoped>
article {
  min-width: 0;
  padding: 20px 24px;
  line-height: 1.6;
}
/* the card is as wide as the page; what is read in it keeps to a width a line can be read at */
article :deep(> *) {
  max-width: 900px;
}
article :deep(h1) {
  margin-top: 0;
  font-size: 22px;
}
article :deep(h2) {
  margin: 1.6em 0 0.5em;
  padding-bottom: 4px;
  border-bottom: 1px solid var(--border);
  font-size: 17px;
  color: var(--text);
  text-transform: none;
  letter-spacing: 0;
}
article :deep(h3) {
  font-size: 15px;
}
article :deep(img) {
  max-width: 100%;
  height: auto;
}
article :deep(pre) {
  padding: 10px 12px;
  overflow-x: auto;
  background: var(--bg);
  border: 1px solid var(--border);
  border-radius: 6px;
}
article :deep(pre code) {
  padding: 0;
  border: 0;
  background: none;
}
article :deep(table) {
  display: block;
  max-width: 100%;
  overflow-x: auto;
  border-collapse: collapse;
}
article :deep(th),
article :deep(td) {
  padding: 6px 10px;
  border: 1px solid var(--border);
  text-align: left;
  vertical-align: top;
}
article :deep(th) {
  background: var(--panel-2);
}
</style>
