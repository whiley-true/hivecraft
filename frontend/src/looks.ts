// The teams' flags, anthems and war cries as the app has them (GET /api/game/teams/looks: what a team's
// leader or the host last put in place, else what the host gave it in the setup), and the one sound the
// browser plays at a time. Shared by the Score and Team pages, and by the host's Set up game page for the
// sounds: whatever is playing can always be stopped.
import { ref } from "vue";
import { get } from "./myteam";

export type LookFile = { id: number; name: string; changed_by: string | null; changed_at: string | null };
export type Kind = "flag" | "anthem" | "war_cry";
export type Look = { team: number; flag: LookFile | null; anthem: LookFile | null; war_cry: LookFile | null; may_change: boolean };

/** Where a team's file is fetched from; its id is in the address, so a changed file is fetched anew. */
export function fileOf(team: number, kind: Kind, file: LookFile) {
  return `/api/game/teams/${team}/files/${kind}?v=${file.id}`;
}

export function useLooks() {
  const looks = ref<Look[]>([]);
  async function load() {
    const answer = await get<{ teams: Look[] }>("/api/game/teams/looks");
    if (answer) looks.value = answer.teams;
  }
  const of = (team: number) => looks.value.find((each) => each.team === team) ?? null;
  const flag = (team: number) => {
    const look = of(team);
    return look?.flag ? fileOf(team, "flag", look.flag) : "";
  };
  return { looks, load, of, flag };
}

// --- the sound playing: one at a time, across the whole app ---

/** The address of the sound that is playing now; "" = none. */
export const sounding = ref("");
let audio: HTMLAudioElement | null = null;

export function stopSound() {
  audio?.pause();
  audio = null;
  sounding.value = "";
}

/** Plays a sound, in place of whatever was playing; the same sound again stops it. False = it could not be played here. */
export async function toggleSound(address: string): Promise<boolean> {
  const same = sounding.value === address;
  stopSound();
  if (same) return true;
  const next = new Audio(address);
  audio = next;
  sounding.value = address;
  next.addEventListener("ended", () => audio === next && stopSound());
  try {
    await next.play();
    return true;
  } catch {
    if (audio === next) stopSound();
    return false;
  }
}
