<script setup lang="ts">
// The latest idea for which module needs which, drawn as a tree from left to right: six tiers, each with one
// module fewer than the one before, in bands by the group of pages a module is likely to open. A proposal
// only: the game holds a team to none of it yet, so it is written out here and asks the API nothing.
// Pointing at a module (or picking it) shows what it needs and what it leads to.
import { computed, ref } from "vue";

type Entry = { id: string; tier: number; row: number; advanced: boolean; name: string; needs: string[]; what: string };

const W = 214;
const H = 50;
const PX = 262;
const PY = 64;
const X0 = 176;
const Y0 = 44;
const WIDTH = X0 + 5 * PX + W + 20;
const HEIGHT = Y0 + 10 * PY + 4;

// the groups of pages, two rows each, top to bottom
const GROUPS = [
  ["Comms", "Chat, sound, alerts, alliances"],
  ["Work", "Turtles, colony, trains"],
  ["Hive", "Storage, crafting, power"],
  ["World", "Maps, positions, defence"],
  ["Team", "Players and their gear"],
];
const TIERS = [6, 5, 4, 3, 2, 1];

const entry = (id: string, tier: number, row: number, name: string, needs: string[], what: string): Entry => ({ id, tier, row, advanced: tier >= 2, name, needs, what });
const ENTRIES: Entry[] = [
  entry("chat", 0, 0, "Chat", [], "Chat features, and free chat inside the hive's boundary."),
  entry("rc", 0, 2, "RC", [], "Remote control of your team's turtles."),
  entry("storage", 0, 4, "Storage", [], "Move and export what is in the hive's storage."),
  entry("energy", 0, 5, "Energy", [], "Watch the hive's power."),
  entry("survey", 0, 7, "Survey", [], "A map of what your scanners and turtles have found."),
  entry("player", 0, 8, "Player", [], "Player features, and free detection of friendly players inside the hive's boundary."),

  entry("audio", 1, 0, "Audio", ["chat"], "Sound at the hive through its speakers: announcements, alarms and music."),
  entry("colony", 1, 3, "Colony", ["storage"], "Citizens, requests and what the builders need."),
  entry("crafting", 1, 4, "Crafting", ["storage"], "Crafting at the hive."),
  entry("mapping", 1, 7, "Mapping", ["survey"], "Plot masks of chunks and blocks from the hive."),
  entry("inventory", 1, 8, "Inventory", ["player"], "Work on your players' inventories and backpacks."),

  entry("relay", 2, 0, "Relay", ["audio"], "Alerts sent outside the game. Chat is needed too, through Audio."),
  entry("automation", 2, 2, "Automation", ["rc", "crafting"], "Farms and workflows at the hive. Storage is needed too, through Crafting."),
  entry("security", 2, 6, "Security", ["energy", "mapping"], "Enemies inside the hive's boundary, raid alerts and force fields."),
  entry("gps", 2, 7, "GPS", ["mapping"], "Positions from the hive, and from a GPS satellite."),

  entry("transit", 3, 3, "Transit", ["colony", "automation"], "Your trains: where they are and where they go."),
  entry("magic", 3, 4, "Magic", ["automation"], "Needed for automated enchanting and brewing."),
  entry("ar", 3, 9, "AR", ["inventory", "gps"], "Work on your players' smart glasses."),

  entry("diplomacy", 4, 1, "Diplomacy", ["relay", "transit"], "Alliances and trade with other teams."),
  entry("recall", 4, 8, "Recall", ["gps", "magic"], "Return to the HiveMind, paid for in experience."),

  entry("api", 5, 4.5, "API", [], "A key of your team's for building your own tools. Needs any 12 modules fitted, whichever they are."),
];
const BY = Object.fromEntries(ENTRIES.map((each) => [each.id, each]));

const at = (each: Entry) => ({ x: X0 + each.tier * PX, y: Y0 + each.row * PY });
const names = (each: Entry) => each.needs.map((id) => BY[id].name).join(" + ");
const under = (each: Entry) => (each.id === "api" ? "Needs any 12 modules" : each.needs.length ? `Needs ${names(each)}` : "Needs a founded hive");

const LINES = ENTRIES.flatMap((to) =>
  to.needs.map((id) => {
    const a = at(BY[id]);
    const b = at(to);
    const [x1, y1, x2, y2] = [a.x + W, a.y + H / 2, b.x, b.y + H / 2];
    const bend = (x2 - x1) / 2;
    return { from: id, to: to.id, path: `M${x1} ${y1} C${x1 + bend} ${y1} ${x2 - bend} ${y2} ${x2} ${y2}` };
  }),
);

const pointed = ref<string | null>(null);
const pinned = ref<string | null>(null);
const chosen = computed(() => BY[pinned.value ?? pointed.value ?? ""] ?? null);
// the chosen module, what it needs and what it unlocks: the rest stands back
const lit = computed(() => {
  const one = chosen.value;
  return one ? new Set([one.id, ...one.needs, ...ENTRIES.filter((each) => each.needs.includes(one.id)).map((each) => each.id)]) : null;
});
const unlocks = computed(() => ENTRIES.filter((each) => chosen.value && each.needs.includes(chosen.value.id)).map((each) => each.name).join(", "));

function pin(id: string) {
  pinned.value = pinned.value === id ? null : id;
}
</script>

<template>
  <div class="tree">
    <ul class="keys">
      <li><span class="swatch basic" /> Basic module (tiers 1 and 2)</li>
      <li><span class="swatch advanced" /> Advanced module (tier 3 on)</li>
      <li>A line runs from a module to the module it unlocks. Each band is a group of pages.</li>
    </ul>
    <p class="about" aria-live="polite">
      <template v-if="chosen">
        <strong>{{ chosen.name }}</strong>
        <span class="muted"> · {{ chosen.advanced ? "Advanced" : "Basic" }} module · tier {{ chosen.tier + 1 }} · {{ under(chosen).toLowerCase() }}</span>
        <br />{{ chosen.what }} <span class="muted">{{ unlocks ? `Unlocks: ${unlocks}.` : "Unlocks nothing further." }}</span>
      </template>
      <span v-else class="muted">Point at a module, or pick one, to see what it needs and what it leads to. An idea only: the game does not hold a team to any of this yet.</span>
    </p>
    <div class="wide">
    <svg :viewBox="`0 0 ${WIDTH} ${HEIGHT}`" :class="{ lit }" role="img" aria-label="Which module needs which, from left to right by tier">
      <template v-for="(group, i) in GROUPS" :key="group[0]">
        <rect v-if="i % 2 === 0" class="band" x="4" :y="Y0 + i * 2 * PY - 7" :width="WIDTH - 8" :height="2 * PY" rx="10" />
        <text class="group" x="20" :y="Y0 + i * 2 * PY + PY - 11">{{ group[0] }}</text>
        <text class="small" x="20" :y="Y0 + i * 2 * PY + PY + 8">{{ group[1] }}</text>
      </template>
      <template v-for="(count, i) in TIERS" :key="i">
        <text class="tier" :x="X0 + i * PX" y="22">Tier {{ i + 1 }}</text>
        <text class="small" :x="X0 + i * PX + 52" y="22">{{ count }} {{ count === 1 ? "module" : "modules" }}</text>
      </template>
      <path v-for="line in LINES" :key="line.from + line.to" class="line" :class="{ on: chosen && (line.from === chosen.id || line.to === chosen.id) }" :d="line.path" />
      <g
        v-for="each in ENTRIES"
        :key="each.id"
        class="module"
        :class="{ advanced: each.advanced, on: lit?.has(each.id) }"
        tabindex="0"
        role="button"
        :aria-pressed="pinned === each.id"
        :aria-label="`${each.name}: ${under(each)}`"
        @mouseenter="pointed = each.id"
        @mouseleave="pointed = null"
        @focus="pointed = each.id"
        @blur="pointed = null"
        @click="pin(each.id)"
        @keydown.enter.prevent="pin(each.id)"
        @keydown.space.prevent="pin(each.id)"
      >
        <rect :x="at(each).x" :y="at(each).y" :width="W" :height="H" rx="9" />
        <text class="name" :x="at(each).x + 14" :y="at(each).y + 22">{{ each.name }}</text>
        <text class="small" :x="at(each).x + 14" :y="at(each).y + 40">{{ under(each) }}</text>
      </g>
    </svg>
    </div>
  </div>
</template>

<style scoped>
.tree {
  --basic: var(--ok);
  --advanced: var(--accent-2);
}
.keys {
  list-style: none;
  margin: 0 0 10px;
  padding: 0;
  display: flex;
  flex-wrap: wrap;
  gap: 6px 22px;
  font-size: 12px;
  color: var(--muted);
}
.keys li {
  display: flex;
  align-items: center;
  gap: 7px;
}
.swatch {
  width: 22px;
  height: 14px;
  border-radius: 4px;
  border: 1.5px solid var(--basic);
  background: color-mix(in srgb, var(--basic) 14%, var(--panel));
}
.swatch.advanced {
  border: 3px solid var(--advanced);
  background: color-mix(in srgb, var(--advanced) 14%, var(--panel));
}
.about {
  margin: 0 0 10px;
  padding: 9px 12px;
  min-height: 60px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
}
/* on a narrow screen the tree keeps a width it can be read at, and is scrolled sideways */
.wide {
  overflow-x: auto;
}
svg {
  display: block;
  width: 100%;
  min-width: 1100px;
  height: auto;
}
text {
  fill: var(--text);
  pointer-events: none;
}
.band {
  fill: var(--panel-2);
}
.group {
  font-size: 16px;
  font-weight: 600;
}
.tier {
  font-size: 14px;
  font-weight: 600;
}
.small {
  font-size: 12.5px;
  fill: var(--muted);
}
.name {
  font-size: 16.5px;
  font-weight: 600;
}
.line {
  fill: none;
  stroke: var(--muted);
  stroke-width: 1.8;
}
.module {
  cursor: pointer;
  outline: none;
}
.module rect {
  fill: color-mix(in srgb, var(--basic) 14%, var(--panel));
  stroke: var(--basic);
  stroke-width: 1.4;
}
.module.advanced rect {
  fill: color-mix(in srgb, var(--advanced) 14%, var(--panel));
  stroke: var(--advanced);
  stroke-width: 3.5;
}
.module:focus-visible rect {
  stroke: var(--accent);
}
/* with a module chosen, only it, what it needs and what it unlocks stay bright */
svg.lit .line {
  opacity: 0.12;
}
svg.lit .module {
  opacity: 0.3;
}
svg.lit .line.on {
  opacity: 1;
  stroke: var(--text);
  stroke-width: 2.6;
}
svg.lit .module.on {
  opacity: 1;
}
</style>
