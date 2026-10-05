export interface HelpText {
  summary: string;
  body?: string[];
  terms?: GlossaryTerm[];
}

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
  'sbom',
  'provisionerStatus',
  'health',
] as const;

export type GlossaryTerm = (typeof GLOSSARY_TERMS)[number];

export interface GlossaryEntry {
  title: string;
  text: string;
}

export type Glossary = Record<GlossaryTerm, GlossaryEntry>;

export function help(text: HelpText): HelpText {
  return text;
}
