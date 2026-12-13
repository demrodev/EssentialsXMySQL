# EssentialsXMySQL

[English](README.md) | **Русский**

Paper-плагин, который автоматически и асинхронно выгружает данные EssentialsX
из YAML-файлов в MySQL. Подходит для аналитики, веб-панелей, резервного
хранения балансов, домов, варпов и китов.

- `groupId`: `me.demro`
- `artifactId`: `EssentialsXMySQL`
- Java 21, Paper 1.21+
- HikariCP и MySQL Connector/J загружаются через `libraries` в `plugin.yml`
- Lombok и JetBrains Annotations
- Вся инициализация вынесена в `Bootstrap`

## Возможности

- Асинхронная синхронизация в отдельном потоке.
- Автоматический запуск по интервалу и ручной запуск командой.
- Защита от параллельных синхронизаций, в том числе при перезагрузке конфига.
- Асинхронная перезагрузка конфигурации без блокировки главного потока.
- Чтение только стабильных файлов: недавно изменённые YAML пропускаются.
- Запись в MySQL одной транзакцией через `INSERT ... ON DUPLICATE KEY UPDATE`.
- Режим зеркала с безопасным удалением устаревших записей.
- Поддержка старого и нового формата миров EssentialsX.
- Восстановление имени игрока из `usercache.json` для старых файлов.
- Корректный JSON с вложенными секциями для содержимого китов.

## Как это работает

Плагин не изменяет файлы EssentialsX и не вмешивается в его работу. Он читает:

```
plugins/Essentials/userdata/<uuid>.yml
plugins/Essentials/warps/<name>.yml
plugins/Essentials/kits.yml
plugins/Essentials/kits/*.yml
```

и переносит данные в MySQL. Файлы читаются в потоке
`EssentialsXMySQL-Sync`, поэтому основной поток сервера не блокируется.
Если один файл повреждён или ещё записывается, он пропускается, а остальные
данные синхронизируются.

Синхронизация выполняется в одной транзакции. При включённом зеркалировании
удаление устаревших строк выполняется в той же транзакции. Если хотя бы один
файл не удалось прочитать, удаление в этом цикле отключается.

## Установка

1. Соберите jar:

   ```bash
   mvn clean package
   ```

   Готовый файл: `target/EssentialsXMySQL-1.0.0.jar`.

2. Положите jar в `plugins/`.
3. Запустите сервер **Paper**. На Spigot секция `libraries` не работает.
   При первом запуске Paper скачает HikariCP и MySQL Connector/J.
4. Укажите доступы к MySQL в `plugins/EssentialsXMySQL/config.yml`.
5. Перезапустите сервер или выполните `/essentialsxmysql reload`.

Плагин может работать без установленного EssentialsX: он будет ждать
появления папки `plugins/Essentials`.

## Команды и права

| Команда | Описание |
|---|---|
| `/essentialsxmysql sync` | Запустить синхронизацию сейчас |
| `/essentialsxmysql status` | Состояние MySQL и последний отчёт |
| `/essentialsxmysql reload` | Асинхронно перечитать `config.yml` |

Алиасы: `/essmysql`, `/exmysql`.

Право: `essentialsxmysql.admin` (по умолчанию только у операторов).

## Конфигурация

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

### Параметры базы данных

- `database.host`, `database.port`, `database.database` — адрес и имя базы.
- `database.username`, `database.password` — учётные данные MySQL.
- `database.table-prefix` — префикс таблиц, только латиница, цифры и `_`.
- `database.pool-size` — размер пула HikariCP (1–32).
- `database.connection-timeout-ms` — таймаут получения соединения (1000–60000).
- `database.use-ssl` — включает SSL при подключении к MySQL.

### Параметры синхронизации

- `sync.enabled` — автоматическая периодическая синхронизация.
- `sync.interval-seconds` — интервал между запусками, минимум 10.
- `sync.initial-delay-seconds` — задержка перед первым запуском.
- `sync.batch-size` — количество записей в одном батче.
- `sync.delete-missing` — режим зеркала, описан ниже.
- `sync.log-successful-syncs` — писать отчёт после успешной синхронизации.
- `sync.sections` — какие наборы данных синхронизировать.

### Параметры источника

- `source.essentials-folder` — папка EssentialsX относительно `plugins/`
  или абсолютный путь.
- `source.resolve-names` — брать имена старых игроков из `usercache.json`.
- `source.min-file-age-seconds` — не читать YAML-файлы, изменённые меньше
  указанного числа секунд назад. Защищает от чтения наполовину записанных
  файлов. По умолчанию 2 секунды.
- `debug` — подробные сообщения уровня FINE в логе плагина.

### Режим зеркала

По умолчанию `sync.delete-missing: false`: MySQL хранит историю, записи не
удаляются. Если включить `true`, строки, исчезнувшие из файлов, удаляются.

Защитные меры:

- удаление не выполняется, если хотя бы один файл не прочитан;
- удаление не выполняется для пустой секции;
- все изменения выполняются в одной транзакции.

Для удаления используется `sync_token`. В режиме зеркала токен обновляется
у каждой строки при каждой синхронизации, поэтому `updated_at` показывает
время последней синхронизации, а не последнего изменения данных.
В обычном режиме токен существующих строк не обновляется, и `updated_at`
меняется только при реальном изменении данных.

## Таблицы

Имена таблиц зависят от `database.table-prefix` (по умолчанию `essx_`).

### `essx_players`

| Колонка | Описание |
|---|---|
| `uuid` | UUID игрока, первичный ключ |
| `name` | Последнее известное имя |
| `balance` | Баланс EssentialsX |
| `nickname` | Никнейм |
| `muted`, `jailed`, `godmode`, `flymode` | Флаги игрока |
| `homes_count` | Количество домов |
| `last_login`, `last_logout` | Время входа и выхода |
| `sync_token` | Служебный токен синхронизации |
| `updated_at` | Время обновления записи |

### `essx_homes`

Ключ `(player_uuid, home)`. Хранит `world_id`, `world_name`, координаты
`x, y, z, yaw, pitch`.

### `essx_warps`

Ключ `name`. Хранит отображаемое имя, мир, координаты и `last_owner`.

### `essx_kits`

Ключ `name`. Хранит задержку, файл-источник и полное содержимое секции
кита в `contents_json`, включая вложенные структуры и нестандартные поля.

### `essx_sync_state`

Служебная таблица с последним статусом, длительностью, количеством записей
и ошибок. Удобна для мониторинга и веб-панелей.

## Требования к MySQL

- MySQL 8.0+ или MariaDB 10.3+;
- права `SELECT, INSERT, UPDATE, DELETE, CREATE` на выбранную базу;
- кодировка `utf8mb4` задаётся автоматически.

Время в `last_login`, `last_logout` и `last_sync_at` записывается в UTC.

## Ограничения

- Синхронизация односторонняя: файлы EssentialsX → MySQL.
- Данные появляются с задержкой до `sync.interval-seconds`.
- Минимальный интервал — 10 секунд.
- Читаются только файлы с UUID в имени (`userdata/<uuid>.yml`).
- Слишком частые полные обходы файлов на больших серверах не рекомендуются.

## Сборка и тесты

```bash
mvn clean verify
```

Jar: `target/EssentialsXMySQL-1.0.0.jar`.

В GitHub Actions настроена сборка с тестами и публикацией артефакта.

## Лицензия

GNU General Public License v3.0. См. [LICENSE](LICENSE).
