/** What a module describes, see `crates/settings/src/description.rs`. */
export interface ModuleSettings {
  id: string;
  /** The values are at `/v1/<path>/settings`. */
  path: string;
  name: string;
  description: string;
  /** Turns the whole module on or off. Null if it is always on. */
  enabled: Setting | null;
  /** All others. */
  settings: Setting[];
}

export type Setting = { name: string; label: string; description: string } & (
  | { type: 'switch'; default: boolean }
  | { type: 'text'; default: string; max_length: number; secret: boolean }
  | { type: 'choice'; default: string; choices: { value: string; label: string }[] }
);

export type SettingValue = boolean | string;

/** See `crates/http-api/src/endpoints/settings.rs`. */
export interface SettingValues {
  values: Record<string, SettingValue>;
  /** Whether there is a value, because secrets are never sent. */
  secrets: Record<string, boolean>;
}
