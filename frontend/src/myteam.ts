// Which team a page about one team shows: a player's own, as the game has them (GET /api/game/teams/mine);
// for the host, who is on none, the one picked from the game's teams (GET /api/game/teams), the first
// until another is. Shared by the Team, Map and Modules pages.
import { computed, ref } from "vue";

export type TeamName = { team: number; name: string; colour: string; defeated: boolean };

// Minecraft's own team colours, as the game shows them
export const HEX: Record<string, string> = { red: "#ff5555", blue: "#5555ff", green: "#55ff55", yellow: "#ffff55", light_purple: "#ff55ff", aqua: "#55ffff", gold: "#ffaa00", white: "#ffffff" };

export async function get<T>(path: string): Promise<T | null> {
  try {
    const response = await fetch(path);
    return response.ok ? await response.json() : null;
  } catch {
    return null;
  }
}

export function useMyTeam() {
  const all = ref<TeamName[]>([]);
  const mine = ref<{ role: string; team: number | null } | null>(null);
  const picked = ref<number | null>(null); // the host's choice
  const loaded = ref(false);
  const down = ref(false); // the app did not answer the last time it was asked

  const isHost = computed(() => mine.value?.role === "host");
  const teams = computed(() => all.value.filter((team) => team.team > 0)); // not the team of the defeated: it has no hive and no chest
  const number = computed(() => {
    if (isHost.value) return teams.value.some((team) => team.team === picked.value) ? picked.value : (teams.value[0]?.team ?? null);
    return mine.value?.team && mine.value.team > 0 ? mine.value.team : null;
  });
  const team = computed(() => teams.value.find((one) => one.team === number.value) ?? null);

  async function load() {
    const [roster, allowed] = await Promise.all([get<{ teams: TeamName[] | null }>("/api/game/teams"), get<{ role: string; team: number | null }>("/api/game/teams/mine")]);
    if (roster) all.value = roster.teams ?? [];
    if (allowed) mine.value = allowed;
    down.value = !roster || !allowed;
    if (!down.value) loaded.value = true;
  }

  return { teams, team, number, picked, isHost, loaded, down, load };
}

/** Ticks into a day of the world as its time of day: a day begins at six in the morning. */
export function timeOfDay(ticks: number) {
  const hour = (Math.floor(ticks / 1000) + 6) % 24;
  const minute = Math.floor(((ticks % 1000) * 60) / 1000);
  return `${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`;
}
