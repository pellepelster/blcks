# Security

How a login lasts. The rules of this document have the prefix `SECURITY`.

- `SECURITY-1` **An app has its own session.** A logged-in user can exchange their session for an app session, which does
  not expire. It ends when an administrator deletes the user or signs them out, or when the secret of the cluster
  changes. An app session has only the rights of a user, also if the user is an administrator. An app session cannot
  make another app session. The admin token cannot make an app session.
