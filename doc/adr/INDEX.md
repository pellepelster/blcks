# Architecture Decision Records

A record says what was decided, why, and what follows from it. A record is not changed after it
is accepted; a later record supersedes it.

| Record                                                                 | Status       | Subject                                                            |
| ---------------------------------------------------------------------- | ------------ | ------------------------------------------------------------------ |
| [0001](0001-undeploy-through-reconciliation.md)                        | accepted     | A deployment is deleted by the reconcile loop that made it         |
| [0002](0002-fan-out-a-service-to-several-servers.md)                   | partly built | A service runs on several servers as one deployment with instances |
| [0003](0003-pre-generated-ssh-host-identity.md)                        | accepted     | A machine gets its ssh host identity before it boots               |
| [0004](0004-every-entity-change-is-an-activity-log-entry.md)           | accepted     | Every entity change makes an activity log entry                    |
| [0005](0005-a-deployment-pins-the-secret-generations-it-rolled-out.md) | accepted     | A deployment pins the secret generations it rolled out             |
| [0006](0006-a-role-marker-carries-the-version-that-wrote-it.md)        | proposed     | A role marker carries the version that wrote it                    |
