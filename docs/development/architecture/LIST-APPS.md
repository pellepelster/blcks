# List apps

What the apps with lists for the users have in common. The rules of this document have the prefix `LIST`.

- `LIST-1` **Each user has a first list.** When a user reads their lists in a list app and never had a list of their
  own there, the node makes a private list for them, e.g. "My groceries". Shared lists of others do not count. A
  deleted list does not come back, also if it was the last one. A new item always names its list, thus no other
  request makes a list as a side effect.
- `LIST-2` **A list is private or shared.** Only its owner sees a private list. Each login sees a shared list, adds,
  changes and deletes all items of it, and changes its icon and its categories. Only the owner renames, shares,
  unshares and deletes a list.
- `LIST-3` **A node reports each change of a list.** When a list or one of its items changes, the node tells each
  connected client of each login that sees the list. A deleted list and a list that is not shared any more also count
  as changed. The node sends only the id of the list, never its data, and the client loads the list again.
- `LIST-4` **Lists of a deleted user do not stay forever.** When an administrator deletes a user, the private lists of
  this user and their photos are deleted after 30 days. If the user is added again before that, the lists stay. The
  shared lists stay, and an administrator can make another user their owner.
