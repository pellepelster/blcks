<p align="center">
  <img src="docs/images/slop-warning.svg" width="100%" alt="Warning: this is a slop repo. Do not use.">
</p>

<h1 align="center">⚠️ THIS IS A SLOP REPO ⚠️</h1>

> [!CAUTION]
> # Until further notice do not touch this sourcecode with a seven foot pole

# blcks

## Command line

`mise cli` uses the API of a node. It needs the admin token in the environment variable `BLCKS_ADMIN_TOKEN`.

```
export BLCKS_ADMIN_TOKEN=local-admin-token-only-for-development
mise cli health
mise cli users add ada@example.org
mise cli mail config host=smtp.example.org port=587 password
mise cli mail enable
mise cli acme setup blcks.example.org --accept-terms
```

- The CLI uses the local cluster of `mise run local:run`. To use a different node, set `BLCKS_URL` or `--url`. The URL
  must start with `https://`, unless the node is on the same computer.
- Do not write a secret value into a command, because other processes can see it. Write only the name of the value, e.g.
  `password`. The CLI then asks for the value.
- `acme setup` gets a certificate from Let's Encrypt and turns HTTPS on. With `--test-server`, you can try it first.
- Each module has the commands `health`, `config`, `enable` and `disable` after its path, e.g. `login email enable`.
  `mise cli modules` shows all modules that you can configure.
- `--json` writes the answer of the node as JSON.
- `mise cli -- --help` shows all commands.
