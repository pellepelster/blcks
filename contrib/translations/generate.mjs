#!/usr/bin/env node
/**
 * Writes translations.yaml: every text a user reads, in both languages, beside the comments and
 * the proposals a person wrote there.
 *
 * Run it from the repository root:
 *
 *     mise run dev:translations
 *
 * The texts are read from the sources every time, so a text changed at its source shows up here on
 * the next run. `comment` and `proposal` are written by a person into translations.yaml and are
 * carried over untouched, thus the file is not one to delete and write again: those two fields
 * live nowhere else.
 *
 * Nothing here removes a comment or a proposal. One whose entry is gone is moved to `orphaned`, and
 * one whose text is already in the source is reported, so that a person decides.
 */
import { createRequire } from "node:module";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

import { extractConsole } from "./extract-console.mjs";
import { extractController } from "./extract-controller.mjs";
import { extractCli } from "./extract-cli.mjs";

const REPO = join(dirname(fileURLToPath(import.meta.url)), "..", "..");
const require = createRequire(
  join(REPO, "blcks-frontend", "node_modules", "x"),
);
const yaml = require("js-yaml");

const OUT = join(REPO, "translations.yaml");

/** The fields a person writes, which a run carries over rather than builds. */
const KEPT = ["comment", "proposal"];

/** A help text, as the catalog holds it, without the keys that carry no words. */
const helpOf = (value) => ({
  summary: value.summary,
  ...(value.body?.length ? { body: value.body } : {}),
  ...(value.terms?.length ? { terms: value.terms } : {}),
});

const valueOf = (entry) =>
  entry.kind === "help" ? helpOf(entry.value) : entry.value;

const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);

/** What the file already holds, by key: the fields a person wrote into it. */
function readKept() {
  if (!existsSync(OUT)) return new Map();
  const document = yaml.load(readFileSync(OUT, "utf8")) ?? {};
  const kept = new Map();

  for (const source of [document.entries, document.orphaned]) {
    for (const [key, entry] of Object.entries(source ?? {})) {
      const carried = {};
      for (const field of KEPT) {
        if (entry?.[field] != null) carried[field] = entry[field];
      }
      if (Object.keys(carried).length) kept.set(key, carried);
    }
  }
  return kept;
}

async function build() {
  const kept = readKept();
  const console_ = await extractConsole(REPO);
  const controller = extractController(REPO);
  const cli = extractCli(REPO);

  const entries = {};
  const counts = { console: 0, controller: 0, cli: 0 };
  const applied = [];
  let withProposal = 0;
  let withoutGerman = 0;

  const add = (key, kind, en, de, at, source) => {
    const entry = { kind };
    if (at) entry.at = at;
    entry.en = en ?? null;
    entry.de = de ?? null;

    const carried = kept.get(key);
    if (carried) {
      kept.delete(key);
      for (const field of KEPT) {
        if (carried[field] != null) entry[field] = carried[field];
      }
    }

    if (entry.proposal) {
      withProposal += 1;
      // a proposal the source already carries is done, and only a person may close its finding
      for (const locale of ["en", "de"]) {
        if (
          entry.proposal[locale] !== undefined &&
          same(entry.proposal[locale], entry[locale])
        ) {
          applied.push(
            `${key} (${locale}, ${entry.proposal.finding ?? "no finding"})`,
          );
        }
      }
    }
    if (de == null) withoutGerman += 1;

    entries[key] = entry;
    counts[source] += 1;
  };

  // the console, where a key exists in either catalog
  for (const key of new Set([...console_.en.keys(), ...console_.de.keys()])) {
    const en = console_.en.get(key);
    const de = console_.de.get(key);
    add(
      `console.${key}`,
      (en ?? de).kind,
      en ? valueOf(en) : null,
      de ? valueOf(de) : null,
      null,
      "console",
    );
  }

  // the controller, whose German is the console override of the same node
  for (const [key, entry] of controller) {
    const override = console_.de.get(
      `services.configuration.${key.replace(/^controller\./, "")}`,
    );
    add(
      key,
      entry.kind,
      entry.value,
      override ? valueOf(override) : null,
      entry.at,
      "controller",
    );
  }

  // the CLI, which has no German at all
  for (const [key, entry] of cli) {
    add(key, entry.kind, entry.value, null, entry.at, "cli");
  }

  const sorted = {};
  for (const key of Object.keys(entries).sort()) sorted[key] = entries[key];

  // what is left was written for an entry that no longer exists; kept rather than dropped
  const orphaned = {};
  for (const key of [...kept.keys()].sort()) orphaned[key] = kept.get(key);

  const document = {
    version: 1,
    generated: new Date().toISOString().slice(0, 10),
    generator: "contrib/translations/generate.mjs",
    about: [
      "Every text a user reads, in English and in German, with the comments and the proposals a",
      "person wrote beside them. `kind`, `at`, `en` and `de` are read from the sources on every",
      "run, so a text is changed at its source and this file is written again. `comment` and",
      "`proposal` are written here by hand and are carried over, thus this file is not one to",
      "delete and write again. Write a note in `comment`, not as a `#` line: a `#` line is lost",
      "when the file is written again. A `de` of null is a text that reaches a German reader in",
      "English.",
    ].join(" "),
    sources: {
      console: {
        en: "blcks-frontend/src/app/i18n/messages.en.ts",
        de: "blcks-frontend/src/app/i18n/messages.de.ts",
      },
      controller: {
        en: "blcks-controller/src/main/kotlin/de/solidblocks/cloud/controller/services",
        de: "the services.configuration overrides of messages.de.ts",
      },
      cli: {
        en: "blcks-cli/internal/cli",
        de: "none; see P2 of doc/reviews/pre-release-review.md",
      },
    },
    counts: {
      ...counts,
      total: Object.keys(entries).length,
      proposals: withProposal,
      withoutGerman,
      orphaned: Object.keys(orphaned).length,
    },
    entries: sorted,
    ...(Object.keys(orphaned).length ? { orphaned } : {}),
  };

  writeFileSync(
    OUT,
    yaml.dump(document, { lineWidth: 100, noRefs: true, quotingType: '"' }),
  );

  process.stdout.write(
    `translations.yaml: ${document.counts.total} entries ` +
      `(console ${counts.console}, controller ${counts.controller}, cli ${counts.cli}), ` +
      `${withProposal} proposals, ${withoutGerman} without German\n`,
  );
  for (const key of Object.keys(orphaned)) {
    process.stdout.write(`  orphaned, its entry is gone: ${key}\n`);
  }
  for (const line of applied) {
    process.stdout.write(
      `  the source already says this, the proposal can go: ${line}\n`,
    );
  }
}

await build();
