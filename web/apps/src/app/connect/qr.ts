import { generate } from 'lean-qr';

/** The light border that a scanner needs to find the code, in modules. */
const QUIET_ZONE = 4;

export interface Qr {
  /** The width and the height, with the border. */
  size: number;
  /** The dark modules, as an SVG path. */
  path: string;
}

export function qr(text: string): Qr {
  const code = generate(text);
  let path = '';
  for (let y = 0; y < code.size; y++) {
    for (let x = 0; x < code.size; x++) {
      if (code.get(x, y)) {
        path += `M${x + QUIET_ZONE} ${y + QUIET_ZONE}h1v1h-1z`;
      }
    }
  }
  return { size: code.size + 2 * QUIET_ZONE, path };
}
