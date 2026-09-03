# ADR 0005: A deployment pins the secret generations it rolled out

Status: accepted, 2026-09-03.

## Context

A deployment is one rollout of a service into an environment. It holds the configuration version
that it rolled out. Everything that reads what a deployment runs reads that version, and not the
newest version of the service. The health check job does this: it reads the configuration at
`deployment.version`, because a probe must read what is deployed.

A secret cannot be in that version. A secret of a service is in the scope of the service
environment, and a configuration version is in the scope of the service. Thus the secrets were in
the `secrets` table only, and each reader took the generation that was active at that moment:

- the resource group of the deployment, through `SecretLookup`, which had no generation;
- the health check of `postgresql-standalone`, which logs in as the superuser;
- the export, which asks the cluster what there is to dump;
- the variables that a linked service gets;
- the connection tab of the console, which shows the passwords to a person.

`SecretsRepository.rotate` makes a new generation. Nothing rotated a secret of a service until now,
thus the fault was not visible. As soon as something does, each of these readers gets a value that
the machine was never given. The health check then reports a healthy instance as unhealthy, because
the instance answers with the password that it was rolled out with. The diff of that deployment
reports a change that no person asked for.

The secrets of a service environment also did not keep their history. `rotate` deletes the retired
generations of a type that has `retainsHistory = false`. Thus the generation that a running
deployment holds was not readable after a rotation.

## Decision

A deployment pins the generation of each secret that it rolled out with, in the same way that it
pins its configuration version.

1. A service type says which secrets it keeps for a pair. `ServiceManager.secrets` answers this from
   the configuration that it is given. `postgresql-standalone` names the superuser password and one
   password for each login role of the configuration. `pages` names the two halves of its publish
   key. `java-spring` names none, because it is configured with the secrets of the services that it
   links to.

2. `ServiceManager.beforeDeploy` mints the secrets of that list that are not there yet. The list is
   also what a rotation rotates. Thus one declaration says what a pair of that type holds.

3. `DeploymentService.create` writes one row of `deployment_secrets` for each secret of that list,
   with the generation that the secret is at. This is in the transaction that makes the deployment.
   The rows are never changed: a deployment is one rollout, and what it rolled out does not change.

4. `DeploymentSecretService` reads them back. `secret` gives the value that the deployment rolled
   out with, `lookup` gives a `SecretLookup` for that generation, and `generation` gives the number.

5. `SecretLookup` takes a generation. The generation is part of the name of the lookup, thus two
   generations of one secret are two resources. A resource that depends on the new generation must
   not resolve to the one that is applied. A lookup with no generation reads the active one, which
   is for a secret that no deployment pins: the ssh key of a machine, the api key of a provider.

6. `DeploymentHealthContext.secret` gives a probe the value that its deployment rolled out with. A
   service manager asks the context, and has no secret service of its own for this. Thus a probe
   cannot read the newest generation by mistake.

7. The secret types of a service environment keep their history:
   `ServicePostgresqlSuperuserPassword`, `ServicePostgresqlUserPassword`, `PagesAccessKey` and
   `PagesSecretKey`. A generation that a deployment pins must stay readable after a rotation
   retires it.

## Consequences

A rotation of a secret of a service does not change what a running deployment provisions, probes,
exports or links. The deployment of the next configuration version is what rolls the new secret out.
A person who rotates a secret must deploy the service to make the rotation effective.

`pages` is different, and on purpose. `PagesService.credentials` reads the active generation, because
a page is published through the S3 endpoint of the controller and not onto a machine. There is no
rolled out copy of that key for a pinned generation to agree with. Thus a rotation of a publish key
stops the retired key immediately, which is what a person wants from it.

The connection tab of the console now shows, for each deployment, the passwords that this deployment
rolled out with. Before, it showed the newest generation, which a client could not connect with
after a rotation.

The retired generations of the four types stay in the `secrets` table. They go away with the tenant,
in the purge. A pair collects one row for each rotation of each of its secrets. This is a small
number of rows, and it is the price of the rule.

A deployment that was made before its type declared a secret pins nothing for it.
`DeploymentSecretService` then reads the active generation, which is the answer that every reader
gave before this record. A pinned generation that is gone reads as nothing, and never as the active
one: a deployment that cannot get the secret it was given must not apply a different one.
