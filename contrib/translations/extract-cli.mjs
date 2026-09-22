/**
 * The texts of `blcks-cli`: what a command says about itself, the headings of a table, the labels
 * of a `get`, and the help of a flag.
 *
 * The CLI carries no catalog and no German, so every entry here is English alone. That gap is P2 of
 * doc/reviews/pre-release-review.md.
 */
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

/** `"a\n" +\n "b"` as kotlin and go both write it, joined back into one string. */
function joined(source, from) {
  const parts = [];
  let index = from;
  while (index < source.length) {
    const quote = source.indexOf('"', index);
    if (quote < 0) break;
    let end = quote + 1;
    let text = "";
    while (end < source.length && source[end] !== '"') {
      if (source[end] === "\\") {
        text +=
          { n: "\n", t: "\t", '"': '"', "\\": "\\" }[source[end + 1]] ??
          source[end + 1];
        end += 2;
      } else {
        text += source[end];
        end += 1;
      }
    }
    parts.push(text);
    const after = source.slice(end + 1, end + 40);
    const plus = after.match(/^\s*\+\s*/);
    if (!plus) return { value: parts.join(""), end: end + 1 };
    index = end + 1 + plus[0].length;
  }
  return parts.length ? { value: parts.join(""), end: index } : null;
}

const lineOf = (source, offset) => source.slice(0, offset).split("\n").length;

export function extractCli(repo) {
  const dir = join(repo, "blcks-cli/internal/cli");
  const entries = new Map();

  for (const file of readdirSync(dir).filter(
    (f) => f.endsWith(".go") && !f.endsWith("_test.go"),
  )) {
    const source = readFileSync(join(dir, file), "utf8");
    const stem = file.replace(/\.go$/, "");

    // `Use: "deployments"` names the command the texts around it belong to
    let command = stem;
    for (const match of source.matchAll(/\b(Use|Short|Long|Example):\s*/g)) {
      const text = joined(source, match.index + match[0].length);
      if (!text) continue;
      const field = match[1].toLowerCase();
      if (field === "use") {
        command = text.value.split(/\s+/)[0];
        continue;
      }
      entries.set(`cli.${stem}.${command}.${field}`, {
        kind: "text",
        value: text.value,
        at: `internal/cli/${file}:${lineOf(source, match.index)}`,
      });
    }

    // the headings of a list and the labels of a get
    for (const match of source.matchAll(
      /\b(Header|Label):\s*"((?:[^"\\]|\\.)*)"/g,
    )) {
      const name = match[2].replace(/\\"/g, '"');
      const kind = match[1] === "Header" ? "column" : "field";
      entries.set(`cli.${stem}.${kind}.${name.replace(/\s+/g, "-")}`, {
        kind: "text",
        value: name,
        at: `internal/cli/${file}:${lineOf(source, match.index)}`,
      });
    }

    // The help of a flag. A declaration may run over several lines, so the call is read to its
    // closing parenthesis rather than to the end of the line. `declareSelectorFlags` declares two
    // flags in one call, and each name is followed by the help that belongs to it.
    for (const match of source.matchAll(
      /\b(?:flags?\.\w*Var\w*|declareSelectorFlags)\(/g,
    )) {
      let depth = 0;
      let end = match.index + match[0].length - 1;
      for (; end < source.length; end++) {
        if (source[end] === "(") depth += 1;
        else if (source[end] === ")") {
          depth -= 1;
          if (depth === 0) break;
        }
      }
      const call = source.slice(match.index, end);
      const strings = [...call.matchAll(/"((?:[^"\\]|\\.)*)"/g)].map((m) =>
        m[1].replace(/\\"/g, '"'),
      );
      const names = strings.filter(
        (text) => /^[a-z][a-z0-9-]*$/.test(text) && !text.includes(" "),
      );
      const helps = strings.filter((text) => text.includes(" "));
      if (names.length === 0 || helps.length === 0) continue;

      // One help each when the counts agree. `declareSelectorFlags` names the group first and
      // then one flag per help, so a single extra name is that group and is skipped.
      const offset = names.length === helps.length + 1 ? 1 : 0;
      names.forEach((name, at) => {
        const help =
          at < offset
            ? null
            : (helps[at - offset] ??
              (at === 0 ? helps[helps.length - 1] : null));
        if (!help) return;
        entries.set(`cli.${stem}.flag.${name}.help`, {
          kind: "text",
          value: help,
          at: `internal/cli/${file}:${lineOf(source, match.index)}`,
        });
      });
    }
  }

  return entries;
}
