<script setup lang="ts">
// The Social page (backend/app/social.py). Two things beside each other:
//
//   the feed    every team's posts, each a photo, a clip or words alone (a title and, if they like, a body, written in
//               the box at the head of the feed), and the teams' declarations among them, newest first; all
//               teams' or one team's. Under a post: its caption, reactions (a player gives one of a few
//               kinds, changes it, or takes it back by pressing it again) and comments. A player deletes
//               their own post or comment; the host any. A post says the day and time of the world, never
//               where it was taken.
//   a player    their reel beside it: the photos they have taken in the game, which nobody else sees until
//               they post one. Post puts a photo on the feed, while they have posts left today and the host
//               has not stopped them; Delete, asked twice, deletes the photo, and its post with it.
//   the host    has the page as Moderation (/moderation), not Social. In the reel's place, who is stopped from posting: the host stops a player for 1 to 7 days
//               of the world, or lets them post again. The host posts nothing and reacts to nothing.
//
// A photo opens bigger when it is pressed. A clip, a short video, shows its first frame until it is
// pressed, and then plays (components/ClipPlayer.vue). The page asks again every quarter of a minute.
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import { auth } from "../auth";
import ClipPlayer from "../components/ClipPlayer.vue";
import { HEX, get, timeOfDay } from "../myteam";

type Photo = { id: number; player: string; caption: string; filter: string; selfie: boolean; day: number | null; time: number | null; taken_at: string; posted: number | null; video: boolean };
type Posting = { daily: number; left_today: number | null; frozen_until: number | null };
type Comment = { id: number; player: string; text: string; day: number | null; time: number | null; at: string; mine: boolean };
type Item = {
  kind: "post" | "declaration";
  id: number;
  at: string;
  day: number | null;
  time: number | null;
  team: number | null;
  team_name: string;
  team_colour: string;
  player: string | null;
  text: string;
  title: string;
  picture: boolean;
  selfie: boolean;
  filter: string;
  video: boolean;
  reactions: Record<string, number>;
  my_reaction: string | null;
  comments: Comment[];
  mine: boolean;
};
type Frozen = { player: string; until_day: number; days_left: number };
type TeamName = { team: number; name: string; colour: string };

const AGAIN_EVERY = 15000;
const PAGE = 30;
const TITLE = 80; // letters in a text post's title, and in its body: what the app takes (social.py)
const BODY = 1000;
const FILTERS: Record<string, string> = { warm: "Warm", mono: "Mono", sepia: "Sepia", vivid: "Vivid", night: "Night" };
const FACES: Record<string, string> = { like: "👍", laugh: "😂", wow: "😮", sad: "😢", fire: "🔥" };
const NAMES: Record<string, string> = { like: "Like", laugh: "Funny", wow: "Wow", sad: "Sad", fire: "Fire" };

const isHost = computed(() => auth.me?.role === "host");
const items = ref<Item[]>([]);
const more = ref(false);
const kinds = ref<string[]>([]);
const posting = ref<Posting | null>(null);
const teams = ref<TeamName[]>([]);
const team = ref<number | "">(""); // whose feed is shown: every team's, or one's
const photos = ref<Photo[]>([]);
const most = ref(0);
const loaded = ref(false);
const down = ref(false);
const problem = ref("");
const busy = ref(false);
const asked = ref(""); // what Delete was pressed once on: "photo:3", "post:7", "comment:9"
const writing = ref<Record<number, string>>({}); // the comment being written under each post
const title = ref(""); // the text post being written
const body = ref("");
const open = ref<{ src: string; text: string; under: string; clip: string } | null>(null); // the picture shown big; "clip" is where its clip is, for one
const viewer = ref<HTMLDialogElement | null>(null);
// the host's
const day = ref<number | null>(null);
const frozen = ref<Frozen[]>([]);
const names = ref<string[]>([]);
const who = ref("");
const days = ref(1);

const when = (one: { day: number | null; time: number | null }, at: string) =>
  one.day === null ? new Date(at).toLocaleString() : `Day ${one.day}${one.time === null ? "" : " · " + timeOfDay(one.time)}`;
const colour = (name: string) => HEX[name] ?? "var(--border)";
const mayPost = computed(() => !!posting.value && posting.value.frozen_until === null && posting.value.left_today !== 0);
const postingSays = computed(() => {
  const state = posting.value;
  if (!state) return "";
  if (state.frozen_until !== null) return `The host has stopped you posting until day ${state.frozen_until}`;
  if (state.left_today === null) return state.daily ? `${state.daily} posts a day` : "";
  return `${state.left_today} of ${state.daily} posts left today`;
});

async function load() {
  const shown = Math.max(PAGE, items.value.length);
  const [feed, roster, reel, stops, people] = await Promise.all([
    get<{ items: Item[]; more: boolean; reactions: string[]; posting: Posting | null }>(`/api/game/feed?limit=${Math.min(100, shown)}${team.value === "" ? "" : "&team=" + team.value}`),
    get<{ teams: TeamName[] | null }>("/api/game/teams"),
    isHost.value ? null : get<{ photos: Photo[]; most: number }>("/api/game/reel"),
    isHost.value ? get<{ day: number | null; frozen: Frozen[] }>("/api/game/social/freezes") : null,
    isHost.value && !names.value.length ? get<{ username: string; is_host: boolean }[]>("/api/players") : null,
  ]);
  down.value = !feed;
  if (!feed) return;
  items.value = feed.items;
  more.value = feed.more;
  kinds.value = feed.reactions;
  posting.value = feed.posting;
  if (roster) teams.value = (roster.teams ?? []).filter((one) => one.team > 0);
  if (reel) {
    photos.value = reel.photos;
    most.value = reel.most;
  }
  if (stops) {
    day.value = stops.day;
    frozen.value = stops.frozen;
  }
  if (people) {
    names.value = people.filter((one) => !one.is_host).map((one) => one.username);
    if (!who.value) who.value = names.value[0] ?? "";
  }
  loaded.value = true;
}
watch(team, () => {
  items.value = [];
  load();
});

async function older() {
  const last = items.value[items.value.length - 1];
  if (!last) return;
  const next = await get<{ items: Item[]; more: boolean }>(`/api/game/feed?limit=${PAGE}&before=${encodeURIComponent(last.at)}${team.value === "" ? "" : "&team=" + team.value}`);
  if (!next) return;
  items.value = [...items.value, ...next.items];
  more.value = next.more;
}

/** Asks the app to do something, says why not where it will not, and reads everything again. */
async function send(method: string, path: string, body?: object) {
  if (busy.value) return false;
  busy.value = true;
  problem.value = "";
  let ok = false;
  try {
    const response = await fetch(path, { method, headers: body ? { "Content-Type": "application/json" } : undefined, body: body ? JSON.stringify(body) : undefined });
    ok = response.ok;
    if (!ok) {
      const detail = (await response.json().catch(() => null))?.detail;
      problem.value = typeof detail === "string" ? detail : "That could not be done.";
    }
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
  busy.value = false;
  asked.value = "";
  await load();
  return ok;
}
/** Deleting is asked twice: the first press only asks. */
function twice(what: string, then: () => void) {
  if (asked.value !== what) asked.value = what;
  else then();
}

const post = (photo: Photo) => send("POST", `/api/game/reel/${photo.id}/post`);
const removePhoto = (photo: Photo) => twice(`photo:${photo.id}`, () => send("DELETE", `/api/game/reel/${photo.id}`));
const removePost = (id: number) => twice(`post:${id}`, () => send("DELETE", `/api/game/feed/${id}`));
const removeComment = (id: number) => twice(`comment:${id}`, () => send("DELETE", `/api/game/feed/comments/${id}`));
const react = (item: Item, kind: string) => send("PUT", `/api/game/feed/${item.id}/reaction`, { kind: item.my_reaction === kind ? null : kind });
async function comment(item: Item) {
  const text = (writing.value[item.id] ?? "").trim();
  if (text && (await send("POST", `/api/game/feed/${item.id}/comments`, { text }))) writing.value[item.id] = "";
}
async function write() {
  if (await send("POST", "/api/game/feed", { title: title.value, body: body.value })) title.value = body.value = "";
}
const stop = () => who.value && send("PUT", `/api/game/social/freezes/${who.value}`, { days: days.value });
const lift = (name: string) => send("DELETE", `/api/game/social/freezes/${name}`);

function show(src: string, text: string, under: string, clip = "") {
  open.value = { src, text, under, clip };
  viewer.value?.showModal();
}
function shut() {
  viewer.value?.close();
  open.value = null;
}

let timer = 0;
onMounted(() => {
  load();
  timer = window.setInterval(() => {
    if (!busy.value) load();
  }, AGAIN_EVERY);
});
onUnmounted(() => window.clearInterval(timer));
</script>

<template>
  <main class="page">
    <header class="page-head">
      <h1>{{ isHost ? "Moderation" : "Social" }}</h1>
      <p v-if="isHost">What the players post on their Social page, for every team to see. You can delete any post or comment, and stop a player posting.</p>
    </header>

    <p v-if="down" class="card err" role="alert">The app is not answering.</p>
    <p v-if="problem" class="card err" role="alert">{{ problem }}</p>

    <div class="cols">
      <section class="card feed">
        <div class="card-head row-between">
          <h2>Feed</h2>
          <div class="tools">
            <span v-if="postingSays" class="muted" :class="{ err: posting?.frozen_until !== null }">{{ postingSays }}</span>
            <label class="pick">
              <span class="muted">Show</span>
              <select v-model="team" aria-label="Whose posts are shown">
                <option value="">All teams</option>
                <option v-for="one in teams" :key="one.team" :value="one.team">{{ one.name }}</option>
              </select>
            </label>
          </div>
        </div>
        <form v-if="!isHost" class="compose" @submit.prevent="write">
          <div class="counted line">
            <input v-model="title" type="text" :maxlength="TITLE" placeholder="New Post Title" aria-label="The title of your post" :disabled="!mayPost" />
            <span class="count" aria-hidden="true">{{ title.length }}/{{ TITLE }}</span>
          </div>
          <div class="counted">
            <textarea v-model="body" rows="3" :maxlength="BODY" placeholder="Description (Optional)" aria-label="What your post says, if more than its title" :disabled="!mayPost" />
            <span class="count" aria-hidden="true">{{ body.length }}/{{ BODY }}</span>
          </div>
          <div class="send">
            <button type="submit" class="primary" :disabled="busy || !mayPost || !title.trim()" :title="mayPost ? '' : postingSays">Post</button>
          </div>
        </form>
        <p v-if="!loaded && !down" class="empty">Loading…</p>
        <p v-else-if="loaded && !items.length" class="empty">
          Nothing here yet. {{ isHost ? "Posts and declarations show here as the players make them." : "Post a photo from your reel, and it shows here for every team." }}
        </p>
        <ol v-else class="items">
          <li v-for="item in items" :key="item.kind + item.id" :class="item.kind" :style="{ '--team': colour(item.team_colour) }">
            <template v-if="item.kind === 'declaration'">
              <p class="who">
                <span class="dot" aria-hidden="true" /><strong>{{ item.team_name || "A team" }}</strong> <span class="muted">declare · {{ when(item, item.at) }}</span>
              </p>
              <p class="said">“{{ item.text }}”</p>
            </template>
            <template v-else>
              <div class="who row-between">
                <p>
                  <span class="dot" aria-hidden="true" /><strong>{{ item.player }}</strong>
                  <span v-if="item.team_name" class="badge">{{ item.team_name }}</span>
                  <span class="muted">{{ when(item, item.at) }}</span>
                </p>
                <button v-if="item.mine" type="button" class="secondary mini" :class="{ danger: asked === `post:${item.id}` }" :disabled="busy" @click="removePost(item.id)">
                  {{ asked === `post:${item.id}` ? "Delete for good?" : "Delete" }}
                </button>
              </div>
              <ClipPlayer v-if="item.video" :src="`/api/game/feed/${item.id}/clip`" :poster="`/api/game/feed/${item.id}/picture`" :alt="item.text || `${item.player}'s clip`" />
              <button v-else-if="item.picture" type="button" class="shot" :aria-label="`Open ${item.player}'s photo`" @click="show(`/api/game/feed/${item.id}/picture`, item.text, `${item.player} · ${when(item, item.at)}`)">
                <img :src="`/api/game/feed/${item.id}/picture`" :alt="item.text || `${item.player}'s photo`" loading="lazy" />
              </button>
              <h3 v-if="item.title" class="title">{{ item.title }}</h3>
              <p v-if="item.text" class="caption" :class="{ words: !item.picture }">{{ item.text }}</p>
              <div class="reactions">
                <button
                  v-for="kind in kinds"
                  :key="kind"
                  type="button"
                  class="react"
                  :class="{ on: item.my_reaction === kind }"
                  :disabled="isHost || busy"
                  :title="NAMES[kind]"
                  :aria-label="`${NAMES[kind]}: ${item.reactions[kind] ?? 0}`"
                  :aria-pressed="item.my_reaction === kind"
                  @click="react(item, kind)"
                >
                  <span aria-hidden="true">{{ FACES[kind] }}</span> {{ item.reactions[kind] ?? 0 }}
                </button>
                <span v-if="item.video" class="badge">Clip</span>
                <span v-if="item.selfie" class="badge">Selfie</span>
                <span v-if="FILTERS[item.filter]" class="badge">{{ FILTERS[item.filter] }}</span>
              </div>
              <ul v-if="item.comments.length" class="comments">
                <li v-for="each in item.comments" :key="each.id">
                  <span><strong>{{ each.player }}</strong> {{ each.text }}</span>
                  <button v-if="each.mine" type="button" class="secondary mini" :class="{ danger: asked === `comment:${each.id}` }" :disabled="busy" @click="removeComment(each.id)">
                    {{ asked === `comment:${each.id}` ? "Delete?" : "Delete" }}
                  </button>
                </li>
              </ul>
              <form v-if="!isHost" class="write" @submit.prevent="comment(item)">
                <input v-model="writing[item.id]" type="text" maxlength="200" placeholder="Write a comment" :aria-label="`Comment on ${item.player}'s post`" />
                <button type="submit" class="secondary" :disabled="busy || !(writing[item.id] ?? '').trim()">Comment</button>
              </form>
            </template>
          </li>
        </ol>
        <button v-if="more" type="button" class="secondary older" @click="older">Show older</button>
      </section>

      <div class="side">
        <section v-if="!isHost" class="card reel">
          <div class="card-head row-between">
            <h2>Your reel</h2>
            <span v-if="loaded" class="muted">{{ photos.length }} of {{ most }} photos</span>
          </div>
          <div v-if="loaded && !photos.length" class="none">
            <span class="mark" aria-hidden="true">◉</span>
            <p>Use your camera in the game, take a photo and choose <strong>Save to reel</strong>. It shows here within a few seconds, and only you see it until you post it.</p>
          </div>
          <ul v-else class="photos">
            <li v-for="photo in photos" :key="photo.id">
              <button
                type="button"
                class="shot"
                :aria-label="`Open the ${photo.video ? 'clip' : 'photo'} from ${when(photo, photo.taken_at)}`"
                @click="show(`/api/game/reel/${photo.id}/picture`, photo.caption, when(photo, photo.taken_at), photo.video ? `/api/game/reel/${photo.id}/clip` : '')"
              >
                <img :src="`/api/game/reel/${photo.id}/picture`" :alt="photo.caption || `${photo.video ? 'Clip' : 'Photo'} from ${when(photo, photo.taken_at)}`" loading="lazy" />
                <span v-if="photo.video" class="play" aria-hidden="true">▶</span>
              </button>
              <p class="caption" :class="{ muted: !photo.caption }">{{ photo.caption || "No caption" }}</p>
              <p class="foot">
                <span class="muted">{{ when(photo, photo.taken_at) }}</span>
                <span v-if="photo.video" class="badge">Clip</span>
                <span v-if="photo.selfie" class="badge">Selfie</span>
                <span v-if="FILTERS[photo.filter]" class="badge">{{ FILTERS[photo.filter] }}</span>
                <span v-if="photo.posted" class="badge ok">Posted</span>
              </p>
              <div class="btns">
                <button v-if="!photo.posted" type="button" class="primary mini" :disabled="busy || !mayPost" :title="mayPost ? 'Put it on the feed for every team' : postingSays" @click="post(photo)">Post</button>
                <button v-else type="button" class="secondary mini" :class="{ danger: asked === `post:${photo.posted}` }" :disabled="busy" @click="removePost(photo.posted)">
                  {{ asked === `post:${photo.posted}` ? "Take down for good?" : "Take down" }}
                </button>
                <button type="button" class="secondary mini" :class="{ danger: asked === `photo:${photo.id}` }" :disabled="busy" @click="removePhoto(photo)">
                  {{ asked === `photo:${photo.id}` ? "Delete for good?" : "Delete" }}
                </button>
              </div>
            </li>
          </ul>
        </section>

        <section v-else class="card stops">
          <div class="card-head row-between">
            <h2>Stopped from posting</h2>
            <span v-if="day !== null" class="muted">It is day {{ day }}</span>
          </div>
          <p v-if="day === null" class="hint">The game has not said what day it is yet, so nobody can be stopped: days of the world cannot be counted.</p>
          <form v-else class="stop" @submit.prevent="stop">
            <label>
              <span class="muted">Player</span>
              <select v-model="who" required>
                <option v-for="name in names" :key="name" :value="name">{{ name }}</option>
              </select>
            </label>
            <label>
              <span class="muted">Days of the world</span>
              <input v-model.number="days" type="number" min="1" max="7" required />
            </label>
            <button type="submit" class="primary" :disabled="busy || !who">Stop posting</button>
          </form>
          <p v-if="!frozen.length" class="hint">Nobody is stopped. A stopped player still reads, reacts and comments, and takes photos for their reel.</p>
          <ul v-else class="frozen">
            <li v-for="one in frozen" :key="one.player" class="row-between">
              <span><strong>{{ one.player }}</strong> <span class="muted">until day {{ one.until_day }} ({{ one.days_left }} {{ one.days_left === 1 ? "day" : "days" }} left)</span></span>
              <button type="button" class="secondary mini" :disabled="busy" @click="lift(one.player)">Let them post</button>
            </li>
          </ul>
        </section>
      </div>
    </div>

    <dialog ref="viewer" class="viewer" @close="open = null" @click.self="shut">
      <template v-if="open">
        <ClipPlayer v-if="open.clip" :key="open.clip" :src="open.clip" :poster="open.src" :alt="open.text || 'Clip'" autoplay class="playing" />
        <img v-else :src="open.src" :alt="open.text || 'Photo'" />
        <div class="under row-between">
          <div>
            <p class="caption" :class="{ muted: !open.text }">{{ open.text || "No caption" }}</p>
            <p class="hint">{{ open.under }}</p>
          </div>
          <button type="button" class="primary" @click="shut">Close</button>
        </div>
      </template>
    </dialog>
  </main>
</template>

<style scoped>
.cols {
  display: grid;
  grid-template-columns: minmax(0, 3fr) minmax(340px, 2fr);
  gap: 20px;
  align-items: start;
}
.side {
  display: grid;
  gap: 20px;
  min-width: 0;
}
@media (max-width: 1100px) {
  .cols {
    grid-template-columns: minmax(0, 1fr);
  }
}
.tools,
.pick {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.compose {
  display: grid;
  gap: 8px;
  margin-bottom: 14px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--border);
}
.compose textarea {
  display: block;
  width: 100%;
  resize: vertical;
  min-height: 64px;
  padding-bottom: 22px;
}
/* a box with how many letters it holds, of how many it may: at the right end of the title, in the bottom right corner of the body */
.counted {
  position: relative;
}
.counted input {
  width: 100%;
  padding-right: 58px;
}
.count {
  position: absolute;
  right: 10px;
  bottom: 6px;
  font-size: 12px;
  line-height: 1;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
  pointer-events: none;
}
.counted.line .count {
  top: 50%;
  bottom: auto;
  transform: translateY(-50%);
}
.send {
  display: flex;
  justify-content: flex-end;
}
.title {
  margin: 0;
  font-size: 16px;
}
.caption.words {
  white-space: pre-line;
}
.items {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 14px;
}
.items > li {
  display: grid;
  gap: 8px;
  min-width: 0;
  background: var(--panel-2);
  border: 1px solid var(--border);
  border-left: 3px solid var(--team);
  border-radius: 8px;
  padding: 10px 12px;
}
.who p,
p.who {
  margin: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: var(--team);
  flex: none;
}
.said {
  margin: 0;
  font-size: 16px;
}
.shot {
  display: block;
  padding: 0;
  border: 0;
  background: #000;
  border-radius: 6px;
  overflow: hidden;
  cursor: zoom-in;
}
.feed .shot img {
  display: block;
  width: 100%;
  max-height: 520px;
  object-fit: contain;
}
.caption {
  margin: 0;
  overflow-wrap: anywhere;
}
.reactions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.react {
  padding: 3px 9px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: var(--panel);
  color: inherit;
  cursor: pointer;
  font-size: 13px;
}
.react.on {
  border-color: var(--accent);
  background: var(--accent-line, var(--panel));
  font-weight: 600;
}
.react:disabled {
  cursor: default;
}
.comments {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 4px;
}
.comments li {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  overflow-wrap: anywhere;
}
.write {
  display: flex;
  gap: 8px;
}
.write input {
  flex: 1;
  min-width: 0;
}
.mini {
  padding: 2px 8px;
  font-size: 12px;
  flex: none;
}
button.danger {
  color: var(--danger);
  border-color: var(--danger-line);
}
.older {
  margin-top: 12px;
}
.photos {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 10px;
}
.photos li {
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
  background: var(--panel-2);
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 6px;
}
.photos .shot {
  position: relative;
  aspect-ratio: 16 / 9;
}
.play {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%);
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: rgba(0, 0, 0, 0.6);
  color: #fff;
  font-size: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  padding-left: 2px;
}
.viewer .playing {
  min-width: min(640px, 86vw);
}
.photos .shot img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.photos .caption {
  font-size: 13px;
}
.foot {
  margin: 0;
  display: flex;
  align-items: center;
  gap: 5px;
  flex-wrap: wrap;
  font-size: 12px;
}
.btns {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: auto;
}
.none {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 30px 10px;
  text-align: center;
  color: var(--muted);
}
.none .mark {
  font-size: 32px;
}
.none p {
  margin: 0;
}
.stop {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.stop label {
  display: grid;
  gap: 4px;
  font-size: 12px;
}
.stop input {
  width: 110px;
}
.frozen {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 6px;
}
.viewer {
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 12px;
  background: var(--panel);
  color: inherit;
  max-width: min(960px, 94vw);
}
.viewer::backdrop {
  background: rgba(0, 0, 0, 0.6);
}
.viewer > img {
  display: block;
  max-width: 100%;
  max-height: 72vh;
  margin: 0 auto;
  border-radius: 6px;
}
.viewer .under {
  margin-top: 10px;
  align-items: flex-end;
}
</style>
