// The sixteen colours of Minecraft's wool, which a flag is made of: a banner is wool, so every pixel of a
// flag is one of these or clear. The same colours, in the same order, and the same measure of nearness as
// the app keeps a flag by (backend/app/wool.py): a flag shown here in wool is saved as it is shown.

export const WOOL: { name: string; hex: string }[] = [
  { name: "White", hex: "#E9ECEC" },
  { name: "Orange", hex: "#F07613" },
  { name: "Magenta", hex: "#BD44B3" },
  { name: "Light blue", hex: "#3AAFD9" },
  { name: "Yellow", hex: "#F8C627" },
  { name: "Lime", hex: "#70B919" },
  { name: "Pink", hex: "#ED8DAC" },
  { name: "Gray", hex: "#3E4447" },
  { name: "Light gray", hex: "#8E8E86" },
  { name: "Cyan", hex: "#158991" },
  { name: "Purple", hex: "#792AAC" },
  { name: "Blue", hex: "#35399D" },
  { name: "Brown", hex: "#724728" },
  { name: "Green", hex: "#546D1B" },
  { name: "Red", hex: "#A12722" },
  { name: "Black", hex: "#141519" },
];
/** A pixel of a flag that has no wool: the banner shows through. */
export const CLEAR = -1;

const RGB = WOOL.map(({ hex }) => [1, 3, 5].map((at) => parseInt(hex.slice(at, at + 2), 16)));

/** The number of the wool nearest a colour: "redmean", in whole numbers, the first of two as near. */
export function nearest(red: number, green: number, blue: number): number {
  let best = 0;
  let least = Infinity;
  RGB.forEach(([r, g, b], index) => {
    const mean = Math.floor((red + r) / 2);
    const far = Math.floor(((512 + mean) * (red - r) ** 2) / 256) + 4 * (green - g) ** 2 + Math.floor(((767 - mean) * (blue - b) ** 2) / 256);
    if (far < least) {
      best = index;
      least = far;
    }
  });
  return best;
}

/** A picture's pixels (red, green, blue, alpha, four numbers each) as wools: one less than half solid is clear. */
export function woolsOf(pixels: Uint8ClampedArray): number[] {
  const cells: number[] = [];
  for (let at = 0; at < pixels.length; at += 4) cells.push(pixels[at + 3] < 128 ? CLEAR : nearest(pixels[at], pixels[at + 1], pixels[at + 2]));
  return cells;
}

/** Wools as a picture's pixels, to draw or to save. */
export function pixelsOf(cells: number[]): Uint8ClampedArray {
  const pixels = new Uint8ClampedArray(cells.length * 4);
  cells.forEach((cell, index) => {
    if (cell !== CLEAR) pixels.set([...RGB[cell], 255], index * 4);
  });
  return pixels;
}
