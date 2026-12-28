# Settings

How the settings of the modules are stored. The rules of this document have the prefix `SETTINGS`.

- `SETTINGS-1` **Settings have keys like the directory of their module.** The key-value store (`DATA-4`) has the
  settings of a module (`MODULE-6`) as one object at `modules/<type>/<id>`, e.g. `modules/openrouter/default`. Each
  setting is an attribute with its name. An individual setting has its own key `modules/<type>/<id>/<name>`, e.g. the
  off switch (`MODULE-8`) at `modules/openrouter/default/enabled`. A setting that is not stored has its default. The
  key-value endpoints of the API never read or change keys below `modules/`, because settings can be secret.
