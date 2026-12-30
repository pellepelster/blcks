# Settings

How the configuration and the settings of the modules are stored. The rules of this document have the prefix `SETTINGS`.

- `SETTINGS-1` **The configuration has a key below its module.** The key-value store (`DATA-4`) has the configuration of
  a module (`MODULE-6`) as one object at `modules/<type>/<id>/configuration`. A value that is not stored has its default.
  The key-value endpoints of the API never read or change keys below `modules/`, because a configuration can be secret.
- `SETTINGS-2` **Each user has own settings.** A module can describe settings that each user changes for themselves,
  e.g. whether an app uses the AI. The API has them at `settings` below the path of the module, and all descriptions at
  `/v1/settings`. The key-value store (`DATA-4`) has them as one object for each user at
  `modules/<type>/<id>/settings/<user>`. A setting that is not stored has its default. A user reads and changes only
  their own settings, and an administrator does not see the settings of others. A user setting is never secret. The
  settings of a deleted user are deleted.
