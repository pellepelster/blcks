/**
 * The console catalogs, read by bundling the TypeScript and importing it: the catalogs are the
 * source of truth for their own shape, so nothing here parses them by hand.
 */
import { execFileSync } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const CLDR = ["zero", "one", "two", "few", "many", "other"];

/** A leaf is a string, a plural (CLDR keys alone) or a help text (it has a summary). */
function kindOf(value) {
  if (typeof value === "string") return "text";
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  const keys = Object.keys(value);
  if (keys.includes("summary")) return "help";
  if (keys.length > 0 && keys.every((k) => CLDR.includes(k))) return "plural";
  return null;
}

function walk(node, prefix, into) {
  for (const [key, value] of Object.entries(node)) {
    const path = prefix ? `${prefix}.${key}` : key;
    const kind = kindOf(value);
    if (kind) {
      into.set(path, { kind, value });
    } else if (value && typeof value === "object" && !Array.isArray(value)) {
      walk(value, path, into);
    }
  }
}

export async function extractConsole(repo) {
  const frontend = join(repo, "blcks-frontend");
  const esbuild = join(frontend, "node_modules", ".bin", "esbuild");
  const out = mkdtempSync(join(tmpdir(), "blcks-translations-"));

  try {
    const load = async (locale) => {
      const bundle = join(out, `${locale}.mjs`);
      execFileSync(
        esbuild,
        [
          join(frontend, "src", "app", "i18n", `messages.${locale}.ts`),
          "--bundle",
          "--format=esm",
          `--outfile=${bundle}`,
          "--log-level=error",
        ],
        { stdio: ["ignore", "ignore", "inherit"] },
      );
      const module = await import(`file://${bundle}`);
      return module[locale];
    };

    const en = new Map();
    const de = new Map();
    walk(await load("en"), "", en);
    walk(await load("de"), "", de);
    return { en, de };
  } finally {
    rmSync(out, { recursive: true, force: true });
  }
}
