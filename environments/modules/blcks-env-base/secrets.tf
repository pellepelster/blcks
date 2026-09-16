# The secrets of the environment. They live here rather than beside the servers
# because they outlive them: a rebuilt machine is handed the same values, and two of
# them cannot be regenerated at all without leaving data behind - see the repository
# paths below. blcks-env-instance takes them as inputs and only writes them into the
# ansible inventory.

resource "random_password" "postgres_superuser" {
  length  = 32
  special = false
}

# One password per application database's owner role; kept in state (like the
# superuser password) so it survives server replacement and stays the single
# source every consumer (ansible, app configs, terraform output) reads from.
resource "random_password" "database" {
  for_each = var.databases

  length  = 32
  special = false
}

resource "random_password" "controller_admin_token" {
  length  = 48
  special = false
}

# The key the controller encrypts the rows of its secrets table with. It belongs to the
# database, not to the server: a backup of the database holds rows that only this key
# decrypts. Do not replace it. Add a new key as a new key version, see
# environments/README.md.
resource "random_password" "controller_secret_key" {
  length  = 48
  special = false
}

resource "random_password" "keycloak_admin" {
  length  = 32
  special = false
}

# Passphrase for the pgBackRest repository encryption. It belongs to the repository,
# not the server: a rotation does not make the existing backups unreadable, because the
# repository path carries a digest of it, but it does start a fresh repository and leave
# the old one behind - which is the same reason it is kept here rather than in the stack
# that is destroyed to rebuild a machine.
resource "random_password" "pgbackrest_cipher" {
  length  = 32
  special = false
}

# Password of the restic repositories, one for every job of the environment. It
# belongs to the repositories rather than to the server, so it is kept in state and a
# replaced machine still reads what the old one wrote. Changing it does not make the
# backups unreadable: the repository path carries a hash of the password, so a rotation
# starts fresh repositories beside the old ones, which stay readable with the old
# password and are cleaned up by hand.
resource "random_password" "restic" {
  length  = 32
  special = false
}

# Passwords of the two VictoriaLogs accounts, kept here so they survive a rebuilt
# environment and stay the single source every consumer reads from: the logs server's
# vmauth config, the controller's queries and the shipper's writes.
resource "random_password" "victorialogs_search" {
  length  = 32
  special = false
}

resource "random_password" "victorialogs_ingest" {
  length  = 32
  special = false
}

# The key the controller signs the machines' write tokens with; its public half is what
# the log store's proxy verifies them against. Here rather than beside the servers, so a
# replaced controller keeps minting tokens the store already accepts.
resource "tls_private_key" "victorialogs_signing" {
  algorithm   = "ECDSA"
  ecdsa_curve = "P256"
}
