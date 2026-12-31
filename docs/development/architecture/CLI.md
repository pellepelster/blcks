# CLI

How the commands of the CLI are formed. The rules of this document have the prefix `CLI`.

- `CLI-1` **A command follows the path of its module.** A command for a module starts with the same parts as the API
  path of the module (`MODULE-5`), e.g. `cli <type> <id> enable`. As in the path, the command has a group or an id only
  if the module has one, e.g. `cli acme enable` or `cli login email disable`. Each module with an off switch
  (`MODULE-8`) has the commands `enable` and `disable`. A command that belongs to no module does not start with a group
  or a type of a module, e.g. `cli health`.
