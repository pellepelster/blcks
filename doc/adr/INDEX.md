# Architecture Decision Records

A record says what was decided, why, and what follows from it. A record is not changed after it
is accepted; a later record supersedes it.

| Record                                               | Status       | Subject                                                            |
| ---------------------------------------------------- | ------------ | ------------------------------------------------------------------ |
| [0001](0001-undeploy-through-reconciliation.md)      | accepted     | A deployment is deleted by the reconcile loop that made it         |
| [0002](0002-fan-out-a-service-to-several-servers.md) | partly built | A service runs on several servers as one deployment with instances |
