# ADR 0003: A machine gets its ssh host identity before it boots

Status: accepted, 2026-09-02.

## Context

blcks speaks to each machine over ssh. The controller reads the health of a server, applies ansible
roles, reads role markers, forwards a port to a database, and takes a database export. The admin
cli opens a shell on a machine.

None of these connections made sure of the machine. `SSHClient` took the host key as an optional
argument, and every caller gave `null`. A null host key made the client use
`AcceptAllServerKeyVerifier`, which accepts each key that the machine offers. Ansible had
`ANSIBLE_HOST_KEY_CHECKING=false` and `StrictHostKeyChecking=no` with `UserKnownHostsFile=/dev/null`.
The wait for ssh of the libvirt wrapper and the config of the admin cli did the same.

So each client accepted each answer at the address that it dialed. A different machine at that
address gets the private key of the server, the passwords in the ansible roles, and the data of the
database.

The reason for this was the sequence of a first boot: a machine makes its own host keys when it
starts, and thus nothing knows the key before the machine exists. The usual answer, trust on first
use, is not applicable to blcks: a machine is made again with the same name and the same address
more frequently than a person looks at a fingerprint, and no person is present at the connection.

## Decision

blcks makes the ssh host identity of a machine before the machine exists, and each client uses it.

1. `ServerService.create` makes an ed25519 key pair for the machine, in the same transaction as the
   key pair that opens the machine. The halves are kept as the secrets `ServerSshHostPrivateKey` and
   `ServerSshHostPublicKey`, in the scope of the server.

2. cloud-init installs the private half on the first boot, through the keys `ssh_keys`,
   `ssh_deletekeys` and `ssh_publish_hostkeys` of the cloud-config. `SshHostKeys` writes this
   fragment for both providers: hetzner gets it as the user data of the server, and libvirt writes
   it into the seed iso of the domain. `ssh_deletekeys` removes the keys that the image made, so the
   machine has this identity only.

3. Each client uses the public half. `SSHClient` takes a `HostVerification` instead of an optional
   key: `Pinned` gives `RequiredServerKeyVerifier` the key, and `Unverified` is the one way to the
   old behavior. The clients that use the ssh command line - ansible, the wait for ssh of the
   libvirt wrapper, and the shell of the admin cli - write a `known_hosts` file for the run and set
   `StrictHostKeyChecking=yes`.

4. `ServerService.sshAccess` gives no access when the server has no host public key. A machine whose
   identity is not known is a machine that nothing here can tell from a different one.

5. The identity is in the scope of the server, not of the placement slot. Only the controller
   connects over ssh, and it reads the secret again at each connection, thus a machine that is made
   again can answer with a new identity. This is different from the wireguard identity, which is in
   the scope of the slot because the devices of a tenant keep it.

## Consequences

A server that has no host key secret cannot be provisioned: `createResourceGroup` refuses it. This
is the same rule as for the key pair that opens the machine.

The user data of a hetzner server holds the private half of the identity. The user data of a hetzner
server stays readable at the metadata service of the machine (`169.254.169.254`), thus each process
on the machine can read the host private key, not only `root`. The machines run only the workloads
that blcks puts on them, thus this is accepted for now. To remove it, the machine must get a new
identity through the first, verified session, and report it back.

`HostVerification.Unverified` stays for the test harness, which is pointed at machines that blcks
did not make. Nothing in the controller is permitted to use it.

The identity is installed on the first boot only. A machine that is made again gets a new key pair
when its server is made again, but a machine that keeps its disk keeps its identity.
