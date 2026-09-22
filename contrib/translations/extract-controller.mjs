/**
 * The texts the controller sends to the console: the create wizard and the editor of every service
 * type, its link variable groups and its connect ports.
 *
 * Read from the Kotlin rather than from a running controller, so the generator needs no stack. The
 * keys are the ids `ServiceFrontendConfiguration` addresses its nodes by, which is what the German
 * overrides in `messages.de.ts` are keyed by too, so the two languages pair up.
 */
import { readFileSync } from "node:fs";
import { join } from "node:path";

const SERVICES = [
  ["pages", "pages/PagesService.kt", "pages/model/PagesServiceConfig.kt"],
  [
    "java-spring",
    "javaspring/JavaSpringService.kt",
    "javaspring/model/JavaSpringServiceConfig.kt",
  ],
  [
    "postgresql-standalone",
    "postgresqlstandalone/PostgresqlStandaloneService.kt",
    "postgresqlstandalone/model/PostgresqlStandaloneServiceConfig.kt",
  ],
];

/** `const val ARTIFACT = "artifact"`, so an attribute named by its constant resolves to its id. */
function constants(...sources) {
  const found = new Map();
  for (const source of sources) {
    for (const [, name, value] of source.matchAll(
      /const val (\w+)\s*=\s*"([^"]*)"/g,
    )) {
      found.set(name, value);
    }
  }
  return found;
}

/** A literal, or the id a constant stands for; null when it is neither. */
function idOf(token, consts) {
  if (!token) return null;
  const literal = token.match(/^"([^"]*)"$/);
  if (literal) return literal[1];
  const bare = token.match(/^[A-Z][A-Z0-9_]*$/);
  return bare ? (consts.get(token) ?? null) : null;
}

/**
 * The string a text parameter carries, which kotlin may write over several lines as
 * `"a " +\n "b"`. Returns the joined value and the line the last part sits on.
 */
function stringFrom(lines, index) {
  let value = "";
  let line = index;
  for (
    let cursor = index;
    cursor < lines.length && cursor < index + 12;
    cursor++
  ) {
    const parts = [...lines[cursor].matchAll(/"((?:[^"\\]|\\.)*)"/g)].map(
      (m) => m[1],
    );
    if (parts.length === 0) {
      if (value) break;
      continue;
    }
    value += parts.join("");
    line = cursor;
    if (!/\+\s*$/.test(lines[cursor])) break;
  }
  return value
    ? {
        value: value.replace(/\\"/g, '"').replace(/\\n/g, "\n"),
        line: line + 1,
      }
    : null;
}

export function extractController(repo) {
  const root = join(
    repo,
    "blcks-controller/src/main/kotlin/de/solidblocks/cloud/controller/services",
  );
  const entries = new Map();

  for (const [type, servicePath, configPath] of SERVICES) {
    const file = join(root, servicePath);
    const source = readFileSync(file, "utf8");
    let consts;
    try {
      consts = constants(source, readFileSync(join(root, configPath), "utf8"));
    } catch {
      consts = constants(source);
    }
    const lines = source.split("\n");

    // The option a `private val <name> =` builds, so `lists = listOf(usersOption)` can nest it.
    const valAttribute = new Map();
    const nestedUnder = new Map();
    let currentVal = null;

    // pass one: which val holds which attribute, and which val is nested in which
    for (const line of lines) {
      const val = line.match(/^\s*private val (\w+)\s*=/);
      if (val) currentVal = val[1];
      const attribute = line.match(
        /^\s*(?:attribute = )?([A-Z][A-Z0-9_]*|"[^"]*"),?\s*$/,
      );
      if (currentVal && attribute && !valAttribute.has(currentVal)) {
        const id = idOf(attribute[1], consts);
        if (id) valAttribute.set(currentVal, id);
      }
      const lists = line.match(/lists = listOf\(([^)]*)\)/);
      if (lists && currentVal) {
        for (const child of lists[1]
          .split(",")
          .map((s) => s.trim())
          .filter(Boolean)) {
          nestedUnder.set(child, currentVal);
        }
      }
    }

    /** `options.databases.users` for a val nested in another. */
    const optionPath = (val) => {
      const names = [];
      for (let at = val; at; at = nestedUnder.get(at)) {
        names.unshift(valAttribute.get(at) ?? at);
        if (names.length > 4) break;
      }
      return `options.${names.join(".")}`;
    };

    // pass two: the texts, under the node they belong to
    let scope = null;
    let item = null;
    let itemIndent = 0;
    let wizardIndent = null;
    let ownConstructor = false;
    currentVal = null;

    const indentOf = (line) => line.match(/^\s*/)[0].length;

    for (let index = 0; index < lines.length; index++) {
      const line = lines[index];
      if (!line.trim()) continue;
      const indent = indentOf(line);

      // a function builds its texts at runtime; only the declared configuration is read here
      if (/^\s*(?:override |private |internal )*(?:suspend )?fun /.test(line)) {
        scope = null;
        item = null;
        wizardIndent = null;
        currentVal = null;
      }

      const val = line.match(/^\s*private val (\w+)\s*=/);
      if (val) {
        currentVal = val[1];
        scope = optionPath(currentVal);
        item = null;
        wizardIndent = null;
        ownConstructor = true;
        continue;
      }
      if (/CreateWizard\(/.test(line)) {
        scope = "create";
        item = null;
        // its own `description =` closes the call, after the steps it holds
        wizardIndent = indent + 4;
      }
      if (/ConfigurationWizardStep\(/.test(line)) {
        const id = idOf(
          lines[index + 1]?.match(/id = (\S+?),?\s*$/)?.[1],
          consts,
        );
        if (id) scope = `steps.${id}`;
        item = null;
      }
      if (/ConfigurationOptionContainer\(/.test(line)) {
        const id = idOf(
          lines[index + 1]?.match(/id = (\S+?),?\s*$/)?.[1],
          consts,
        );
        if (id) scope = `containers.${id}`;
        item = null;
      }
      // an option inside a list option: `TextConfigurationOption(NAME, ...)`
      const opened = line.match(
        /\s(?:Text|Number|Boolean|Choice)ConfigurationOption(?:\.dropdown)?\((.*)$/,
      );
      // the first constructor after a `private val` builds that option itself, whatever its
      // kind, so the options nested in a list option start only after it
      if (
        ownConstructor &&
        /\w*ConfigurationOption(?:\.dropdown)?\(/.test(line)
      ) {
        ownConstructor = false;
      } else if (opened && scope?.startsWith("options.")) {
        // the id is the first argument, on this line or on the one below it
        const here = opened[1].match(/^\s*([A-Z][A-Z0-9_]*|"[^"]*")/);
        const below = lines[index + 1]?.match(
          /^\s*([A-Z][A-Z0-9_]*|"[^"]*"),?\s*$/,
        );
        const id = idOf(here?.[1] ?? below?.[1], consts);
        if (id) {
          item = id;
          itemIndent = indent;
        }
      }

      const oneLiner = opened && /\)\s*,?\s*$/.test(line);
      for (const field of ["title", "description", "keyLabel", "valueLabel"]) {
        if (oneLiner && item !== null && scope?.startsWith("options.")) {
          const inline = line.match(
            new RegExp(`${field} = "((?:[^"\\\\]|\\\\.)*)"`),
          );
          if (inline && !inline[1].includes("${")) {
            entries.set(`controller.${type}.${scope}.${item}.${field}`, {
              kind: "text",
              value: inline[1].replace(/\\"/g, '"'),
              at: `${servicePath}:${index + 1}`,
            });
          }
          continue;
        }
        if (!new RegExp(`^\\s*${field} =`).test(line)) continue;
        const text = stringFrom(lines, index);
        // interpolated: built for each row at runtime, not a text to translate
        if (!text || text.value.includes("${")) continue;

        // back at the indentation of the option that holds the items, so the item is closed
        if (item !== null && indent < itemIndent) item = null;

        let path = scope;
        if (wizardIndent !== null && indent === wizardIndent) path = "create";
        else if (item !== null && scope?.startsWith("options."))
          path = `${scope}.${item}`;
        if (!path) continue;

        entries.set(`controller.${type}.${path}.${field}`, {
          kind: "text",
          value: text.value,
          at: `${servicePath}:${text.line}`,
        });
      }

      for (const choice of line.matchAll(
        /DropdownChoice\("([^"]*)",\s*([^)]+)\)/g,
      )) {
        if (choice[1].includes("${") || !scope) continue;
        const id =
          idOf(choice[2].trim(), consts) ?? choice[2].trim().replace(/"/g, "");
        if (/[^\w.-]/.test(id)) continue;
        const owner =
          item !== null && scope.startsWith("options.")
            ? `${scope}.${item}`
            : scope;
        entries.set(`controller.${type}.${owner}.choices.${id}`, {
          kind: "text",
          value: choice[1],
          at: `${servicePath}:${index + 1}`,
        });
      }
    }
  }

  return entries;
}
