# Keevo sync server

The server is a standalone Ktor/SQLite distribution for one private dataset. It
uses Keevo's JVM core to validate the financial state of every accepted write.
It has no HTTP listener, public enrollment endpoint for administrators or
request/body logging. See the [sync protocol](../docs/sincronizacao-privada.md).

## Build and check

With JDK 17 and Gradle 8.11.1, run from the repository root:

```sh
./android/gradlew -p server test :core:test installDist
```

The wrapper is shared with Android, but `-p server` uses separate Gradle settings
and does not require an Android SDK. The distribution is in
`server/build/install/keevo-server/`.

The distribution includes `tools/keevo_backup.py` for private online SQLite
backups, integrity checks, retention and isolated recovery rehearsals.
See the [operator runbook](../docs/recuperacao-sync.md) for upgrade, rollback
and client reconciliation after replacing a dataset.

The local SQLite/CAS timings use synthetic data. [100,000-expense benchmark](../docs/benchmark-100k.md)

The attachment extension is optional. Set `KEEVO_CAS_ROOT` to a private
absolute directory writable by the service. Optional `KEEVO_CAS_MAX_BYTES`
and `KEEVO_CAS_MAX_OBJECT_BYTES` set the total and per-object limits. The default
limits are 1 GiB and 20 MiB. Old financial clients still use the same v1 routes.
The new binary upgrades SQLite to schema 3. See the
[attachment protocol and storage contract](../docs/anexos-cas.md).

## Debian 13 deployment files

`deploy/keevo.service` is a template for a preconfigured dedicated `keevo`
service user/group. Install the reviewed distribution and configuration under
paths matching the template. Keep the unit disabled until TLS and access controls
are configured. This repository ships no certificates or credentials.

- `KEEVO_DB` points to the private SQLite file. Back up the database consistently
  with SQLite's backup facilities or while the service is stopped. Keep backup
  copies private. Restoring an old server snapshot requires an explicit recovery
  procedure, not continuing normal sync against the same clients.
- `KEEVO_BIND` must be a specific private LAN or loopback address. Restrict access
  in the host firewall to the intended local subnet. Do not forward the port to
  the internet. Validate host firewall policy independently before enabling service.
- Use a PKCS#12 certificate and key with a SAN matching the HTTPS hostname or IP
  configured on devices. Use a server leaf certificate with `serverAuth` EKU. For
  a private CA, import its public certificate in Keevo and compare its SHA-256
  fingerprint before pairing. See [private CA setup](../docs/tls-ca-privada.md). systemd loads
  the keystore/password as credentials. For manual runs set `KEEVO_TLS_KEYSTORE`
  and `KEEVO_TLS_PASSWORD_FILE` to external paths, plus `KEEVO_TLS_ALIAS`.
- Configure the tightest useful read permissions and keep the state directory
  writable by the dedicated user. Review logs and check TLS validation from the
  target Android device before rollout.

The operator CLI uses the same database path and needs no TLS credentials:

```sh
sudo -u keevo env KEEVO_DB=/var/lib/keevo/sync.sqlite /opt/keevo-server/bin/keevo-server invite
sudo -u keevo env KEEVO_DB=/var/lib/keevo/sync.sqlite /opt/keevo-server/bin/keevo-server invite r
sudo -u keevo env KEEVO_DB=/var/lib/keevo/sync.sqlite /opt/keevo-server/bin/keevo-server devices
sudo -u keevo env KEEVO_DB=/var/lib/keevo/sync.sqlite /opt/keevo-server/bin/keevo-server permissions DEVICE_ID
sudo -u keevo env KEEVO_DB=/var/lib/keevo/sync.sqlite /opt/keevo-server/bin/keevo-server permissions DEVICE_ID rc
sudo -u keevo env KEEVO_DB=/var/lib/keevo/sync.sqlite /opt/keevo-server/bin/keevo-server revoke DEVICE_ID
```

Send the invitation to the intended device through a private channel. It is a
single-use secret valid for ten minutes. Run `invite` in an operator terminal
rather than redirecting it to logs. If pairing succeeds on the server but the
response is lost, revoke that unused device and issue a new invitation.

Permissions are operator-managed. Use `r` for read, `c` for create, `u` for
update, `d` for delete, or `-` for none. A scoped invite applies the rights at
pairing. The default invite grants `rcud`, matching the original v1 client.
The device list includes rights after the device name. The Android sync engine
needs `r` to track server revisions.

Back up the SQLite database consistently before testing rollout. The new binary
migrates SQLite schema 1 to 2 to 3 and preserves existing credentials, invitations
and financial data. The RC.3 backend uses schema 2. Rehearse the upgrade and
rollback on a copy. Restoring a snapshot after further accepted writes requires
client reconciliation. See the [CAS integration upgrade guide](../docs/integracao-cas.md).

## Connect an Android device

Open **Ajustes → Sincronização privada** and enter the server's HTTPS origin.
Follow the [CA fingerprint and connection check](../docs/tls-ca-privada.md)
before submitting the invite. For a populated dataset, export a local Keevo
backup first and choose **Entrar em conjunto existente**. When the server
replica is applied, it becomes the active shared history and the previous
local state goes into the app's recovery slot. Review any local-only entries
before joining. Use **Publicar em servidor vazio** only for initial setup.

## Replacing a lost pairing

Run the local CLI under the service account with the existing KEEVO_DB.
Use a private terminal because the replacement invitation appears once on
standard output. Do not capture it in logs. Check the full UUID with
`keevo-server devices`. Display names can repeat.

```sh
keevo-server replace-device DEVICE_UUID --confirm
```

This revokes the active UUID and issues a single-use ten-minute invitation
with its previous permissions in one transaction. An optional last argument
such as `r`, `rcu` or `-` explicitly overrides those permissions. Pair with
the existing dataset. Reusing the display name is safe. Pairing creates a
new UUID and credential. Historical operations and ownership stay intact.
Unconfirmed uploads owned by the revoked device are not reassigned.

If interrupted, check `devices` before taking further action. An active old
UUID means the transaction did not commit. If revoked, never reactivate it.
If the invitation was lost, check for unexpected new devices, wait for
expiry, then use `invite` with the intended permissions explicitly. If a new
device was created but its response was lost, identify and revoke that UUID
before reissuing. Do not publish a restored ledger over an existing dataset.
Only this CLI requires the updated distribution. It operates on schema 3
without a service restart or a new HTTP endpoint.
