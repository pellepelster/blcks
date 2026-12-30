# Settings

How the settings of the modules are stored. The rules of this document have the prefix `SETTINGS`.

- `SETTINGS-1` **Admin settings have keys like the directory of their module.** The key-value store (`DATA-4`) has the
  admin settings of a module (`MODULE-6`) as one object at `modules/<type>/<id>`, e.g. `modules/openrouter/default`.
  Each setting is an attribute with its name. An individual setting has its own key `modules/<type>/<id>/<name>`, e.g.
  the off switch (`MODULE-8`) at `modules/openrouter/default/enabled`. A setting that is not stored has its default.
  The key-value endpoints of the API never read or change keys below `modules/`, because settings can be secret.
- `SETTINGS-2` **Each user has own settings.** A module can describe user settings, which each user changes for
  themselves, e.g. whether an app uses the AI for them. The API has them at `settings` below the path of the module,
  and all descriptions at `/v1/settings`. The key-value store (`DATA-4`) has them as one object for each user at
  `modules/<type>/<id>/user-settings/<user>`. A setting that is not stored has its default. A user reads and changes
  only their own settings, and an administrator does not see the settings of others. A user setting is never secret.
  When a user is deleted, their settings are deleted.
- `SETTINGS-4` **The config file only forms the cluster.** The config file of a node has only what the node needs to
  start or join its cluster, and the admin token. The admin token is there because nobody can log in to a new cluster
  without it. All settings of modules are in the key-value store (`DATA-4`).
