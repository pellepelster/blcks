/**
 * The shape of one help entry in the catalog: what a view, a tab or a field explains when a
 * reader asks. The catalog holds words alone; the help drawer and the field shell lay them out.
 *
 * A help text is not a subtitle. The subtitle says what the page is; the help says why the thing
 * exists, what it changes and what cannot be undone, and names the glossary terms the page uses.
 */
export interface HelpText {
  /** One sentence: what this is for. */
  summary: string;
  /** Paragraphs below the summary, for a thing one sentence does not explain. */
  body?: string[];
  /** The glossary terms the reader meets here, rendered with their definitions. */
  terms?: GlossaryTerm[];
}

/**
 * The glossary terms the console defines, in the order the glossary document names them. A
 * help entry names its terms from this list, and `common.glossary` carries the definition of
 * every one of them in every locale, so a term cannot be named without being defined.
 */
export const GLOSSARY_TERMS = [
  'environment',
  'service',
  'serviceType',
  'link',
  'deployment',
  'activeDeployment',
  'serviceEnvironment',
  'server',
  'serverType',
  'domain',
  'domainVerification',
  'sbom',
  'provisionerStatus',
  'health',
] as const;

export type GlossaryTerm = (typeof GLOSSARY_TERMS)[number];

/** The title and the definition of one glossary term. */
export interface GlossaryEntry {
  title: string;
  text: string;
}

/** Every term, defined. Typed as a record so a locale that skips one fails the build. */
export type Glossary = Record<GlossaryTerm, GlossaryEntry>;

/**
 * Marks a catalog entry as a help text, the way `plural()` marks a counted one, so a term it
 * names is checked against the glossary and the entry's type is {@link HelpText} in `Messages`.
 */
export function help(text: HelpText): HelpText {
  return text;
}
