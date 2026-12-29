/** What each user has for themselves, see `crates/settings/src/description.rs`. */
export interface UserSettings {
  id: string;
  /** The own values are at `/v1/<path>/settings`. */
  path: string;
  name: string;
  description: string;
  settings: Setting[];
}

/** What an administrator changes for everybody. The values are at `/v1/<path>/admin/settings`. */
export interface ModuleSettings extends UserSettings {
  /** Turns the whole module on or off. Null if it is always on. */
  enabled: Setting | null;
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
  /** The names of those that only the config file of the node can change. */
  from_file?: string[];
}
