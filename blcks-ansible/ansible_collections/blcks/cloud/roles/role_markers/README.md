# `role_markers` role

Records which roles were applied to the host, so a later diff can ask the host
itself instead of trusting a record kept somewhere else.

The role writes one file per applied role below
`role_markers_dir/role_markers_scope`, named after the role and holding a
fingerprint of the role, the inputs it was applied with, and the files the role
itself holds - so a release that changed a role's tasks or templates applies
that role again, even when every input stayed the same:

```
/var/lib/blcks/roles/<scope>/blcks.cloud.storage    <fingerprint>
/var/lib/blcks/roles/<scope>/blcks.cloud.common     <fingerprint>
```

Key behaviours:

- **Applied last.** Ansible stops a play at the first failing task, so the
  markers only appear when every role before them ran through. A run that failed
  leaves the markers of the run before it, which no longer match what is being
  applied - or leaves none at all.
- **A marker of a role that is no longer applied is removed.** It would go on
  saying that role is applied, and the diff would keep comparing against it.
- **One directory per scope.** Several deployments can apply roles to one host,
  and two of them applying `blcks.cloud.common` with different inputs must not
  overwrite each other's word.
- **Below `/var/lib`.** The markers are state the role maintains, which the FHS
  puts under `/var/lib/<subsystem>`; `/etc` is where an operator's configuration
  lives. `/var/lib` is on the machine's local disk, so the markers go with the
  machine - which is the point of them.
- **World readable.** The markers are read back over ssh as the login account,
  which is not `root` on every image.

A host that was deleted and created again carries no markers, however cleanly
the roles ran on the host before it. That is the case this exists for: it is what
no record kept beside the host can answer.

`RoleMarkersRole` fills the two required vars, and `RoleMarkers` in the same
module defines the fingerprint and reads the markers back. `RoleContent`, beside
it, digests what a role holds; a role that applies another one through
`import_role` answers for that role's files as well, which it states in a map
because `meta/main.yml` declares `dependencies: []` for every role here.
