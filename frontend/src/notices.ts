// What waits for the player to decide (GET /api/game/notices), shared by the small window that asks
// (components/Notices.vue) and the notification bar at the foot of the sidebar (App.vue), which counts them
// kind by kind. "Later" puts a notice away in this tab for ten minutes; the bar still counts it, and a click
// on its kind there brings it back at once.
import { computed, ref } from "vue";

export type Kind = "vote" | "alliance";
export type Notice = { id: string; kind: Kind; title: string; text: string; declaration: number | null; team: number | null; other: number | null };

const LATER = 10 * 60 * 1000;
const KEPT = "hc.notices.later";

export const notices = ref<Notice[]>([]);
export const later = ref<Record<string, number>>({}); // when each put-away notice comes back
export const nowAt = ref(Date.now());
try {
  later.value = JSON.parse(sessionStorage.getItem(KEPT) ?? "{}");
} catch {
  later.value = {};
}

function keep() {
  try {
    sessionStorage.setItem(KEPT, JSON.stringify(later.value));
  } catch {
    /* kept for this page alone */
  }
}

/** The notices not put away. */
export const shown = computed(() => notices.value.filter((notice) => (later.value[notice.id] ?? 0) <= nowAt.value));

/** How many wait, of each kind: put away or not. */
export const counts = computed(() => {
  const found: Record<Kind, number> = { alliance: 0, vote: 0 };
  for (const notice of notices.value) if (notice.kind in found) found[notice.kind] += 1;
  return found;
});

export function postpone(notice: Notice) {
  later.value = { ...later.value, [notice.id]: Date.now() + LATER };
  keep();
}

/** Brings back every notice of a kind that was put away. */
export function bringBack(kind: Kind) {
  const of = new Set(notices.value.filter((notice) => notice.kind === kind).map((notice) => notice.id));
  later.value = Object.fromEntries(Object.entries(later.value).filter(([id]) => !of.has(id)));
  nowAt.value = Date.now();
  keep();
}

export async function loadNotices() {
  nowAt.value = Date.now();
  try {
    const response = await fetch("/api/game/notices");
    if (response.ok) notices.value = (await response.json()).notices;
  } catch {
    /* asked again soon */
  }
}
