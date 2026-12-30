<img src="https://cdn.worldvectorlogo.com/logos/couchbase.svg" width="300" alt="Couchbase" />

# Couchmove

[![Build](https://github.com/tayebchlyah/couchmove/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/tayebchlyah/couchmove/actions/workflows/build.yml)
[![Maven Central](https://img.shields.io/maven-central/v/com.github.differentway/couchmove)](https://central.sonatype.com/artifact/com.github.differentway/couchmove)
[![License](https://img.shields.io/github/license/tayebchlyah/couchmove)](LICENSE)

Couchmove is an open-source migration tool for [Couchbase](https://www.couchbase.com/). It tracks, manages and applies the changes in your buckets, like [Flyway](https://flywaydb.org) or [Liquibase](https://www.liquibase.org) do for SQL databases.

Put your changes in a folder, with a version in each name. Couchmove runs the new ones in order, and remembers what it ran. There is no configuration file.

```
db/migration
├── V1__create_collections.n1ql      SQL++ (N1QL) statements
├── V1.1__insert_users/              JSON documents
├── V2__user_search.fts              Search index
├── V3__audit.eventing               Eventing functions
└── V4__user.json                    Views (design document)
```

You can use it as a [Java library](#java-library) or from the [command line](#command-line).

**Contents:** [Install](#install) · [Java library](#java-library) · [Command line](#command-line) · [Write migrations](#write-migrations) · [Variables](#variables) · [Deferred indexes](#deferred-indexes) · [How it works](#how-it-works) · [When a migration fails](#when-a-migration-fails) · [Limitations](#limitations) · [Contribute](#contribute)

## Install

**Maven**

```xml
<dependency>
    <groupId>com.github.differentway</groupId>
    <artifactId>couchmove</artifactId>
    <version>3.5</version>
</dependency>
```

**Gradle**

```groovy
implementation 'com.github.differentway:couchmove:3.5'
```

**Homebrew**

```bash
brew install tayebchlyah/couchmove/couchmove
```

If Homebrew refuses to upgrade an earlier installation, run `brew trust --formula tayebchlyah/couchmove/couchmove` one time.

**Docker**

```bash
docker pull ghcr.io/tayebchlyah/couchmove:v3.5
```

**Download:** the [releases](https://github.com/tayebchlyah/couchmove/releases) have standalone builds for Linux, macOS and Windows, which do not need Java, and `couchmove-3.5.zip`, which needs Java 8 or later.

### Compatibility

| | Versions |
| --- | --- |
| Java | 8 or later |
| Couchbase Server | Tested on 7.0.3, 7.6.14 and 8.0.5 |
| Couchbase Java SDK | 3.x |

## Java library

Create a `Couchmove` object and call `migrate()`:

```java
Cluster cluster = Cluster.connect("couchbase://localhost", "username", "password");
Bucket bucket = cluster.bucket("my-bucket");

new Couchmove(bucket, cluster).migrate();
```

`migrate()` throws a `CouchmoveException` if a migration fails.

By default, Couchmove reads the migrations in `db/migration`. To use a different folder, give its path. It can be a folder on the disk or in the classpath:

```java
new Couchmove(bucket, cluster, "couchbase/changelog").migrate();
```

To run the migrations in a specific collection, give this collection instead of the bucket. Couchmove creates the scope and the collection if they do not exist:

```java
Collection changelog = bucket.scope("my-scope").collection("changelog");
new Couchmove(changelog, cluster, "db/migration").migrate();
```

This collection has three uses:

- Couchmove saves its [history](#history) in it.
- Documents that are not in a sub-folder go into it.
- Its scope is the value of the `${scope}` [variable](#variables).

### Spring Boot

```java
@Configuration
public class CouchmoveConfiguration {

    @Bean(initMethod = "migrate")
    public Couchmove couchmove(Cluster cluster) {
        return new Couchmove(cluster.bucket("my-bucket"), cluster);
    }
}
```

> [!IMPORTANT]
> With Spring Boot 3.2 or later, Couchmove cannot read migrations that are inside the executable jar ([#48](https://github.com/tayebchlyah/couchmove/issues/48)). It fails with `The change path 'db/migration' is not a directory`. Use one of these solutions:
>
> - Put the migrations in a folder next to the jar, and give its path to Couchmove.
> - [Extract the jar](https://docs.spring.io/spring-boot/reference/packaging/efficient.html) before you run it: `java -Djarmode=tools -jar app.jar extract`.

## Command line

```bash
couchmove \
  --URL couchbase://localhost \
  --username Administrator \
  --password password \
  --bucket my-bucket \
  --change-log-path db/migration
```

With Docker, mount the folder that contains the migrations:

```bash
docker run --rm -v "$PWD/db/migration:/migrations" ghcr.io/tayebchlyah/couchmove:v3.5 \
  -U couchbase://my-server -u Administrator -p password -b my-bucket -c /migrations
```

| Option | Description |
| --- | --- |
| `-U`, `--URL` | Connection string of the cluster. **Required** |
| `-u`, `--username` | User name. **Required** |
| `-p`, `--password` | Password. **Required** |
| `-b`, `--bucket` | Bucket. **Required** |
| `-c`, `--change-log-path` | Folder that contains the migrations. **Required** |
| `-S`, `--scope` | Scope to use. Created if it does not exist. Default: `_default` |
| `-C`, `--collection` | Collection to use. Created if it does not exist. Default: `_default` |
| `-V`, `--variable` | [Variables](#variables): `-V env=prod,tenant=acme` or `-V env=prod -V tenant=acme` |
| `--build-n1ql-indexes` | Build the [deferred indexes](#deferred-indexes) after the migration |
| `-v`, `-vv` | Show debug logs (`-v`) or all the logs (`-vv`) |
| `--version` | Show the version |
| `-h`, `--help` | Show the help |

The exit code is `0` if the migration is successful. If it fails, the exit code is not `0`, so a CI/CD pipeline stops.

For a TLS connection, use `couchbases://`. You can also set [SDK options](https://docs.couchbase.com/java-sdk/current/ref/client-settings.html) in the connection string, for example a longer query timeout:

```bash
couchmove -U "couchbase://localhost?timeout.queryTimeout=10m" ...
```

## Write migrations

### Naming

The name of each file or folder is `V<version>__<description>.<extension>`:

| Part | Rule |
| --- | --- |
| `V` | Always an uppercase `V` |
| Version | Numbers with dots: `1`, `1.1`, `2.10`. Each version must be unique |
| `__` | **Two** underscores |
| Description | Letters without accents, digits, underscores and spaces only |
| Extension | `.n1ql`, `.fts`, `.eventing` or `.json`. No extension for a folder of documents |

Versions are compared as numbers: `1.10` is after `1.9`.

> [!WARNING]
> Be careful with these names:
>
> - **Hyphens:** Couchmove ignores a file such as `V2__update-client.n1ql`, without a warning. Use `V2__update_client.n1ql`.
> - **Underscores in the version:** `V2_1` is not `2.1`, and runs after `V10`. Use dots.
> - **Long numbers:** a version larger than 2147483647, such as `20240101120000`, is compared as text. Use it only if all your versions have the same length. `20240101.1200` does not have this problem.

### SQL++ (N1QL) statements

A `.n1ql` file contains one or more statements, separated by `;`. Couchmove removes the `--` and `/* */` comments, and replaces the [variables](#variables).

`V1__create_collections.n1ql`

```sql
-- Collections and indexes
CREATE SCOPE `${bucket}`.`shop` IF NOT EXISTS;
CREATE COLLECTION `${bucket}`.`shop`.`users` IF NOT EXISTS;
CREATE COLLECTION `${bucket}`.`shop`.`eventing` IF NOT EXISTS;

/* Built later, see "Deferred indexes" */
CREATE INDEX users_by_email IF NOT EXISTS ON `${bucket}`.`shop`.`users`(email)
    WITH {"defer_build": true};
```

`IF NOT EXISTS` needs Couchbase Server 7.1 or later. For an earlier version, remove it.

Do not put `;`, `--` or `/*` inside a text value: Couchmove does not make a difference between text and code. For such values, import a document instead.

### Documents

A folder without an extension contains JSON documents. The file name, without `.json`, is the document ID. The sub-folders give the scope and the collection. Couchmove creates them if they do not exist.

```
V1.1__insert_users
├── config.json                  → document "config" in the current collection
├── users
│   └── user::1.json             → document "user::1" in the "users" collection of the current scope
└── shop
    └── orders
        └── order::1.json        → document "order::1" in the "orders" collection of the "shop" scope
```

If a document already exists, it is replaced. Files that are not `.json` are ignored. Variables are **not** replaced in documents.

### Search indexes

A `.fts` file contains the [definition](https://docs.couchbase.com/server/current/search/search-index-params.html) of a Search (FTS) index. Variables are replaced.

`V2__user_search.fts`

```json
{
  "name": "user_search",
  "type": "fulltext-index",
  "sourceType": "couchbase",
  "sourceName": "${bucket}",
  "params": {
    "doc_config": {
      "mode": "scope.collection.type_field",
      "type_field": "type"
    },
    "mapping": {
      "default_mapping": {
        "enabled": false
      },
      "types": {
        "shop.users": {
          "enabled": true,
          "dynamic": true
        }
      }
    }
  }
}
```

The name of the index is the `name` in the file, not the description of the migration.

**To update an index**, add a new migration that contains the full definition, with the same `name`. This needs Couchmove 3.5 or later. An index that belongs to a different bucket is never replaced.

If you export a definition from the Couchbase web console, **remove the `uuid` field**, even if it is empty. If you keep it, the migration can fail with `IndexNotFoundException` or `IndexExistsException`.

### Eventing functions

A `.eventing` file contains a list of functions, in the format of the [Eventing REST API](https://docs.couchbase.com/server/current/eventing/eventing-api.html). This is also the format that you get when you export a function from the web console. Variables are replaced.

`V3__audit.eventing`

```json
[
  {
    "appname": "audit",
    "appcode": "function OnUpdate(doc, meta) {\n    log(\"Document updated\", meta.id);\n}",
    "depcfg": {
      "source_bucket": "${bucket}",
      "source_scope": "shop",
      "source_collection": "users",
      "metadata_bucket": "${bucket}",
      "metadata_scope": "shop",
      "metadata_collection": "eventing"
    },
    "version": "evt-7.0.3-7031-ee",
    "enforce_schema": false,
    "settings": {
      "dcp_stream_boundary": "everything",
      "deployment_status": false,
      "processing_status": false,
      "execution_timeout": 60,
      "language_compatibility": "6.6.2",
      "log_level": "INFO",
      "n1ql_consistency": "none",
      "num_timer_partitions": 128,
      "timer_context_size": 1024,
      "user_prefix": "eventing",
      "worker_count": 1
    }
  }
]
```

The bucket, scope and collection for the metadata must exist. If a function with the same `appname` exists, it is replaced.

### Views

A `.json` file contains a design document. Its name is the description of the migration, with underscores: `V4__user.json` creates the design document `user`.

`V4__user.json`

```json
{
  "views": {
    "by_username": {
      "map": "function (doc, meta) {\n  if (doc.type == \"user\") {\n    emit(doc.username, null);\n  }\n}"
    }
  }
}
```

Views need a bucket with the **Couchstore** storage backend. Couchbase 8.0 creates buckets with Magma by default, and Magma does not support views. For new projects, use SQL++ indexes.

## Variables

Couchmove replaces `${name}` in `.n1ql`, `.fts` and `.eventing` files. Two variables are always available:

| Variable | Value |
| --- | --- |
| `${bucket}` | Name of the bucket |
| `${scope}` | Name of the scope that you gave to Couchmove, or `_default` |

You can add your own variables, for example for values that change between environments.

**Java**

```java
Map<String, String> variables = new HashMap<>();
variables.put("env", "prod");
variables.put("tenant", "acme");

new Couchmove(bucket, cluster, "db/migration", variables).migrate();
```

**Command line**

```bash
couchmove ... -V env=prod,tenant=acme
```

**Migration**

```sql
UPSERT INTO `${bucket}` (KEY, VALUE)
VALUES ("settings", {"env": "${env}", "tenant": "${tenant}"});
```

- An unknown variable is not replaced and does not cause an error. `${unknown}` stays as it is.
- To write `${env}` without replacement, use `$${env}`.
- You cannot change the value of `bucket` and `scope`.
- Couchmove does not escape the values. Do not use values that come from users.
- If you change the value of a variable, the migrations that already ran do not run again.

## Deferred indexes

To create several indexes faster, create them with `"defer_build": true`, then build them together after the migration.

**Java**

```java
couchmove.migrate();

couchmove.buildN1qlDeferredIndexes("shop", "users");
couchmove.waitForN1qlIndexes("shop", "users", Duration.ofMinutes(5));
```

| Java method | Indexes |
| --- | --- |
| `buildN1qlDeferredIndexes()` | Collection that you gave to Couchmove |
| `buildN1qlDeferredIndexes(scope)` | All the collections of a scope |
| `buildN1qlDeferredIndexes(scope, collection)` | One collection |

The three `waitForN1qlIndexes` methods work in the same way, with a maximum duration as the last parameter.

**Command line**

```bash
couchmove ... --build-n1ql-indexes               # collection given with -S and -C
couchmove ... --build-n1ql-indexes shop          # all the collections of the scope
couchmove ... --build-n1ql-indexes shop.users    # one collection
```

The command line starts the build, but does not wait until the indexes are ready.

## How it works

For each run, Couchmove:

1. Takes a lock, so that only one process changes the bucket.
2. Reads the migrations in the folder and sorts them by version.
3. Compares them with the history in Couchbase.
4. Runs the new migrations in order, and saves the result of each one.
5. Releases the lock.

You can run it at each start of your application. If there is nothing new, it does nothing.

### History

Each migration has a document `changelog::<version>` in the collection that you gave to Couchmove, or in the default collection of the bucket:

```json
{
  "version": "1.1",
  "description": "insert users",
  "type": "DOCUMENTS",
  "script": "V1.1__insert_users",
  "checksum": "a0a22c9dfa42...",
  "status": "EXECUTED",
  "order": 2,
  "runner": "jenkins",
  "timestamp": 1798630484043,
  "duration": 12
}
```

| Status | Meaning |
| --- | --- |
| `EXECUTED` | The migration was successful |
| `FAILED` | The migration failed. It runs again the next time |
| `SKIPPED` | The version is lower than the last executed one. It does not run |

### Rules

- **Do not change a migration that was executed.** Couchmove compares the checksums and stops with `ChangeLog checksum doesn't match`. To make a change, add a new migration. You can change the description.
- **Always add higher versions.** If you add `V1.5` after `V2` was executed, Couchmove skips it with a warning, and does not run it later.

To accept a changed file without running it again, set its checksum to `null`:

```sql
UPDATE `my-bucket` USE KEYS "changelog::3" SET checksum = null;
```

### Lock

If another process has the lock, Couchmove does not wait: it stops immediately with `Unable to acquire lock`. If several instances of your application start at the same time, run Couchmove one time before you start them, for example with the command line.

If the process is killed during a migration, the lock stays. Make sure that no migration is running, then delete it:

```sql
DELETE FROM `my-bucket` USE KEYS "DATABASE_CHANGELOG_LOCK";
```

If you gave a collection to Couchmove, use this collection in the two statements above.

## When a migration fails

Couchmove marks the migration as `FAILED`, releases the lock, and stops with an error that contains the cause. The next migrations do not run. The previous ones stay executed.

**There is no rollback.** Couchmove sends the statements one by one, without a transaction. The statements that ran before the error stay applied.

To continue:

1. Read the cause in the error and correct the migration file. You can change a migration that failed.
2. Run Couchmove again. It runs the failed migration again **from the first statement**, then the next ones.

For this reason, write statements that you can run two times:

- `CREATE INDEX ... IF NOT EXISTS` instead of `CREATE INDEX` (Couchbase Server 7.1 or later).
- `UPSERT` instead of `INSERT`.
- For large changes, small migrations instead of one large file.

To cancel a migration that was successful, add a new migration that does the opposite. Before an important change, make a [backup](https://docs.couchbase.com/server/current/backup-restore/backup-restore.html).

Couchmove tries again automatically after some temporary Couchbase errors, for example when a collection was just created and is not ready.

## Limitations

- **Amount of data:** Couchmove has no limit, but it is not a bulk import tool. It loads all the documents of a folder in memory and saves them one by one. For large volumes, use [cbimport](https://docs.couchbase.com/server/current/tools/cbimport.html).
- **Duration:** a statement must finish before the query timeout of the SDK, which is 75 seconds by default. For a long statement, increase it in the [connection string](#command-line), or in Java:

  ```java
  Cluster cluster = Cluster.connect("couchbase://localhost",
      ClusterOptions.clusterOptions("username", "password")
          .environment(env -> env.timeoutConfig(timeout -> timeout.queryTimeout(Duration.ofMinutes(10)))));
  ```

- **Rollback:** there are no undo migrations. See [When a migration fails](#when-a-migration-fails).
- **Spring Boot executable jars:** see [Spring Boot](#spring-boot).

## Contribute

Issues and pull requests are welcome. You need JDK 17 and Docker.

```bash
./gradlew test               # unit tests
./gradlew integrationTest    # integration tests, on Couchbase in Docker
./gradlew integrationTest -PcouchbaseImage=couchbase:enterprise-7.6.14
```

Couchmove is available under the [Apache 2.0 license](LICENSE).
