# EssentialsXMySQL

**English** | [Русский](README.ru.md)

A Paper plugin that automatically and asynchronously exports EssentialsX data
from YAML files to MySQL. It is intended for analytics, web dashboards, and
backup storage of balances, homes, warps, and kits.

- `groupId`: `me.demro`
- `artifactId`: `EssentialsXMySQL`
- Java 21, Paper 1.21+
- HikariCP and MySQL Connector/J are loaded through `libraries` in `plugin.yml`
- Lombok and JetBrains Annotations
- All initialization is handled by `Bootstrap`

## Features

- Asynchronous synchronization in a dedicated thread.
- Scheduled automatic runs and manual runs via a command.
- Protection against overlapping synchronizations, including during config reloads.
- Asynchronous configuration reload without blocking the server thread.
- Stable file reads: recently modified YAML files are skipped.
- Single-transaction writes to MySQL using `INSERT ... ON DUPLICATE KEY UPDATE`.
- Mirror mode with safe deletion of stale rows.
- Support for both legacy and modern EssentialsX world formats.
- Player name recovery from `usercache.json` for old files.
- Correct nested JSON for kit contents.

## How it works

The plugin does not modify EssentialsX files and does not interfere with its
operation. It reads:

```
plugins/Essentials/userdata/<uuid>.yml
plugins/Essentials/warps/<name>.yml
plugins/Essentials/kits.yml
plugins/Essentials/kits/*.yml
```

and writes the data to MySQL. Files are read on the
`EssentialsXMySQL-Sync` thread, so the main server thread is never blocked.
If a file is corrupted or is still being written, it is skipped and the
remaining data is synchronized.

Synchronization is performed in a single transaction. When mirror mode is
enabled, stale rows are deleted in the same transaction. If at least one file
cannot be read, deletion is disabled for that cycle.

## Installation

1. Build the jar:

   ```bash
   mvn clean package
   ```

   Output: `target/EssentialsXMySQL-1.0.0.jar`.

2. Place the jar in `plugins/`.
3. Start a **Paper** server. The `libraries` section does not work on Spigot.
   On first startup, Paper downloads HikariCP and MySQL Connector/J.
4. Configure MySQL credentials in `plugins/EssentialsXMySQL/config.yml`.
5. Restart the server or run `/essentialsxmysql reload`.

The plugin can run without EssentialsX installed: it will wait for the
`plugins/Essentials` directory to appear.

## Commands and permissions

| Command | Description |
|---|---|
| `/essentialsxmysql sync` | Run synchronization now |
| `/essentialsxmysql status` | Show MySQL state and the latest report |
| `/essentialsxmysql reload` | Reload `config.yml` asynchronously |

Aliases: `/essmysql`, `/exmysql`.

Permission: `essentialsxmysql.admin` (operators only by default).

## Configuration

```yaml
database:
  host: localhost
  port: 3306
  database: essentials
  username: root
  password: ''
  table-prefix: 'essx_'
  pool-size: 6
  connection-timeout-ms: 10000
  use-ssl: false

sync:
  enabled: true
  interval-seconds: 300
  initial-delay-seconds: 10
  batch-size: 500
  delete-missing: false
  log-successful-syncs: true
  sections:
    players: true
    warps: true
    kits: true

source:
  essentials-folder: 'Essentials'
  resolve-names: true
  min-file-age-seconds: 2

debug: false
```

### Database options

- `database.host`, `database.port`, `database.database` — database address and name.
- `database.username`, `database.password` — MySQL credentials.
- `database.table-prefix` — table prefix; only Latin letters, digits, and `_`.
- `database.pool-size` — HikariCP pool size (1–32).
- `database.connection-timeout-ms` — connection acquisition timeout (1000–60000).
- `database.use-ssl` — enables SSL for MySQL connections.

### Synchronization options

- `sync.enabled` — enables scheduled automatic synchronization.
- `sync.interval-seconds` — interval between runs, minimum 10.
- `sync.initial-delay-seconds` — delay before the first run.
- `sync.batch-size` — number of rows per batch.
- `sync.delete-missing` — mirror mode, described below.
- `sync.log-successful-syncs` — log a report after a successful sync.
- `sync.sections` — which data sets to synchronize.

### Source options

- `source.essentials-folder` — EssentialsX directory relative to `plugins/`,
  or an absolute path.
- `source.resolve-names` — recover old player names from `usercache.json`.
- `source.min-file-age-seconds` — do not read YAML files modified less than
  the configured number of seconds ago. This prevents reading partially
  written files. Default: 2 seconds.
- `debug` — verbose FINE-level messages in the plugin log.

### Mirror mode

By default, `sync.delete-missing` is `false`: MySQL keeps history and rows are
not deleted. When set to `true`, rows that no longer exist in the source files
are deleted.

Safety measures:

- deletion is skipped if at least one file could not be read;
- deletion is skipped for an empty section;
- all changes are applied in a single transaction.

Deletion uses `sync_token`. In mirror mode, the token is refreshed for every
row on every synchronization, so `updated_at` shows the time of the latest
synchronization rather than the last data change. In normal mode, the token of
existing rows is not updated, and `updated_at` changes only when data actually
changes.

## Tables

Table names depend on `database.table-prefix` (default: `essx_`).

### `essx_players`

| Column | Description |
|---|---|
| `uuid` | Player UUID, primary key |
| `name` | Last known name |
| `balance` | EssentialsX balance |
| `nickname` | Nickname |
| `muted`, `jailed`, `godmode`, `flymode` | Player flags |
| `homes_count` | Number of homes |
| `last_login`, `last_logout` | Login and logout timestamps |
| `sync_token` | Internal synchronization token |
| `updated_at` | Row update timestamp |

### `essx_homes`

Key: `(player_uuid, home)`. Stores `world_id`, `world_name`, and coordinates
`x, y, z, yaw, pitch`.

### `essx_warps`

Key: `name`. Stores the display name, world, coordinates, and `last_owner`.

### `essx_kits`

Key: `name`. Stores the delay, source file, and the complete kit section in
`contents_json`, including nested structures and non-standard fields.

### `essx_sync_state`

Service table containing the latest status, duration, row counts, and error
counts. Useful for monitoring and web dashboards.

## MySQL requirements

- MySQL 8.0+ or MariaDB 10.3+;
- `SELECT, INSERT, UPDATE, DELETE, CREATE` permissions on the target database;
- `utf8mb4` encoding is configured automatically.

`last_login`, `last_logout`, and `last_sync_at` are stored in UTC.

## Limitations

- Synchronization is one-way: EssentialsX files → MySQL.
- Data becomes available with a delay of up to `sync.interval-seconds`.
- The minimum interval is 10 seconds.
- Only files with a UUID in the name are read (`userdata/<uuid>.yml`).
- Full file scans at very short intervals are not recommended on large servers.

## Build and tests

```bash
mvn clean verify
```

Jar: `target/EssentialsXMySQL-1.0.0.jar`.

GitHub Actions runs the build, tests, and publishes the jar as a workflow artifact.

## License

GNU General Public License v3.0. See [LICENSE](LICENSE).
