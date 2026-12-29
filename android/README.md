# Android apps

The apps for the grocery lists, the notes and the todo lists. They are a copy of the apps of
[swiss-army-knife](https://github.com/pellepelster/swiss-army-knife), commit `84586c45`.

**The apps cannot use blcks yet.** They use the API of swiss-army-knife, which `api/openapi.json` describes. blcks has
other paths, no login for apps, and no notes or todo lists.

- `core` has the parts that all apps use. `testing` has the parts that all tests use.
- `api` makes the types of the requests and the responses from `api/openapi.json`.
- `apps.txt` has the names of the apps. Each app is a directory with this name.
- `images` has the icons.

| Command | Result |
| --- | --- |
| `mise run android:sdk` | Installs the Android SDK in `$ANDROID_HOME`, or in `~/Android/Sdk` |
| `mise run android:test` | Runs the tests of all apps |
| `mise run android:build` | Builds the release APKs in `android/build`. They have no signature, thus a phone does not install them |
