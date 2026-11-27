# Java Social Network

A Java console application developed for **MAP (Advanced Programming Methods)**. Lab 6 adds SQL pagination for users and friends on top of Lab 5's PostgreSQL persistence.

The application manages users and friendships, counts communities, and identifies the most sociable community by its longest simple path.

[Romanian lab notes](readme.txt)

## Contents

- [Overview](#overview)
- [Technology stack](#technology-stack)
- [Architecture](#architecture)
- [SQL pagination](#sql-pagination)
- [Persistence modes](#persistence-modes)
- [Database schema](#database-schema)
- [Getting started](#getting-started)
- [Testing](#testing)
- [SQL injection protection](#sql-injection-protection)
- [Error handling](#error-handling)
- [Design decisions and limitations](#design-decisions-and-limitations)
- [Running a demonstration](#running-a-demonstration)
- [Earlier labs](#earlier-labs)

## Overview

The console supports:

- Adding and deleting users.
- Adding and deleting undirected friendships.
- Browsing users and the friends of a selected user in DATABASE mode.
- Counting communities (connected components), including isolated users.
- Finding the community containing the longest simple path, measured in edges. A simple path never visits a user twice.

Community analysis builds an undirected graph from the repositories. Connected components use iterative depth-first traversal, and longest paths use recursive search with backtracking. When communities tie on path length, the first encountered is selected. Traversal order is unspecified.

## Technology stack

| Tool | Version / role |
| --- | --- |
| Java | JDK 27; configured Gradle toolchain |
| Gradle | 9.8.0, through the included wrapper |
| PostgreSQL | Relational persistence; installed separately |
| PostgreSQL JDBC driver | 42.7.7 |
| JUnit Jupiter | 5.11.4 (JUnit 5) |
| IntelliJ IDEA | Optional IDE; import the Gradle project |

## Architecture

`Main` wires the configured repositories, validators, services, and console UI.

| Area | Responsibility |
| --- | --- |
| Domain | `User`, `Friendship`, and the normalized composite `FriendshipId` |
| Validation | Common user rules, friendship rules, and composable `Validator<T>` functions |
| Repositories | Generic `Repository<ID, E extends HasId<ID>>`, specialized user/friendship contracts, and MEMORY, FILE, DATABASE implementations |
| Repository selection | `RepositoryFactory` maps `RepositoryType` values to `Supplier` functions and constructs only the selected mode |
| Services | `UserService` coordinates validation and deletion cleanup; `FriendshipService` manages relationships |
| Community analysis | `CommunityService` derives graphs and computes components and longest paths |
| Console UI | `ConsoleUI` reads menu input and delegates to services |

### Project structure

Gradle compiles Java sources from `src/` and tests from `test/`.

```text
ReteaDeSocializare/
├── README.md
├── readme.txt
├── LAB5_TESTING.md
├── build.gradle.kts
├── settings.gradle.kts
├── gradlew
├── gradlew.bat
├── gradle/wrapper/
│   ├── gradle-wrapper.jar
│   └── gradle-wrapper.properties
├── data/
│   ├── prietenii.txt
│   ├── utilizatori.txt
│   └── utilizatori_corupti.txt
├── src/
│   ├── Main.java
│   ├── domain/
│   │   ├── Event.java
│   │   ├── Friendship.java
│   │   ├── FriendshipId.java
│   │   ├── HasId.java
│   │   ├── Message.java
│   │   ├── Page.java
│   │   ├── User.java
│   │   └── UserCriteria.java
│   ├── main/resources/config.example.properties
│   ├── repository/
│   │   ├── AbstractFileRepository.java
│   │   ├── FriendshipPagingRepository.java
│   │   ├── FriendshipRepository.java
│   │   ├── InMemoryFriendshipRepository.java
│   │   ├── InMemoryRepository.java
│   │   ├── InMemoryUserRepository.java
│   │   ├── PagingRepository.java
│   │   ├── Repository.java
│   │   ├── RepositoryException.java
│   │   ├── RepositoryFactory.java
│   │   ├── RepositoryType.java
│   │   ├── UserPagingRepository.java
│   │   ├── UserRepository.java
│   │   ├── db/
│   │   │   ├── FriendshipDbRepository.java
│   │   │   ├── JdbcErrors.java
│   │   │   └── UserDbRepository.java
│   │   └── file/
│   │       ├── FriendshipFileRepository.java
│   │       └── UserFileRepository.java
│   ├── service/
│   │   ├── CommunityService.java
│   │   ├── FriendshipService.java
│   │   └── UserService.java
│   ├── ui/
│   │   ├── ConsoleUI.java
│   │   └── UI.java
│   ├── util/paging/
│   │   ├── Page.java
│   │   └── Pageable.java
│   └── validation/
│       ├── FriendshipValidator.java
│       ├── UserValidator.java
│       ├── ValidationException.java
│       └── Validator.java
└── test/
    ├── CommunityServiceTest.java
    ├── ConsolePaginationTest.java
    ├── FriendshipDbRepositoryIntegrationTest.java
    ├── FriendshipFileRepositoryTest.java
    ├── FriendshipIdTest.java
    ├── FriendshipServiceTest.java
    ├── FriendshipTest.java
    ├── FriendshipValidatorTest.java
    ├── InMemoryRepositoryTest.java
    ├── JdbcRepositoryContractTest.java
    ├── JdbcTestSupport.java
    ├── PagingTest.java
    ├── UserDbRepositoryIntegrationTest.java
    ├── UserFileRepositoryTest.java
    ├── UserServiceTest.java
    ├── UserTest.java
    ├── UserValidatorTest.java
    └── repository/db/JdbcErrorsTest.java
```

### Repository contract

| Method | Result and meaning |
| --- | --- |
| `findOne(ID id)` | `Optional<E>` containing the matching entity, or empty if absent |
| `findAll()` | `Iterable<E>` of stored entities |
| `findAll(Predicate<E> rule)` | Default method returning a filtered `List<E>` using streams |
| `save(E entity)` | Returns `void` and inserts a new entity. DATABASE user inserts require a `null` ID and assign the generated ID to the supplied object |
| `delete(ID id)` | `Optional<E>` containing the deleted entity, or empty if absent |
| `update(E entity)` | Empty `Optional<E>` on success, or the supplied entity when its ID is absent |

Validation and argument handling depend on the implementation. In MEMORY mode, the services enforce domain rules for console operations. Updates are available through the Java repository API.

## SQL pagination

In DATABASE mode, console option `7` calls `UserService.getUsersOnPage(Pageable)` and option `8` calls `FriendshipService.getFriendsOnPage(Long, Pageable)`. `UserPagingRepository` combines `UserRepository` with the generic `PagingRepository`, which defines `findAllOnPage(Pageable)`. `FriendshipPagingRepository` extends `FriendshipRepository` with `findFriendsOnPage(Long, Pageable)`. MEMORY and FILE implement the base repository contracts. Community analysis reads all users and friendships.

`util.paging.Pageable` validates the zero-based page index and positive size and calculates a `long` offset. `util.paging.Page<E>` holds an unmodifiable copy of the result list and a `long` total count across all pages. The older `domain.Page` is an empty placeholder.

PostgreSQL orders both listings by user ID and applies `LIMIT` and `OFFSET`. For each friend page, the service first checks that the selected user exists. The repository then joins matching friendships to their other endpoint to fetch the friends in one query. For both listings, the page query and a separate `COUNT(*)` query share a read-only repeatable-read transaction, so they read the same snapshot.

The console displays one-based page numbers. Use `N` for next, `P` for previous, and `Q` to return to the menu. An empty listing displays a message and returns to the menu. If a deletion removes the requested page and rows remain, the console reloads the last available page. Each fetch uses a fresh database snapshot and recalculates the page count, so concurrent writes can shift rows between pages. Deep offsets and exact counts can become expensive on large tables.

## Persistence modes

| Mode | Storage | User IDs | Key behavior |
| --- | --- | --- | --- |
| `MEMORY` | In-memory entity references | Supplied explicitly | Data is lost when the process exits |
| `FILE` | UTF-8 text files | Supplied explicitly | Semicolon-separated records; names cannot contain semicolons, LF, or CR |
| `DATABASE` | PostgreSQL through JDBC | Generated by PostgreSQL | Prepared statements bind parameters; saved data survives application restarts |

Set the case-sensitive `repository.type` property to `MEMORY`, `FILE`, or `DATABASE`. The console reads the local configuration file at startup and requires only the settings for the selected mode. **Restart the application after editing configuration.**

FILE uses `users.file` and `friendships.file`. Each line represents either `id;firstName;lastName` or `id1;id2;ISO-LocalDateTime`. Loading trims fields, ignores blank rows, and reports and skips invalid rows. Missing files start empty and are created on the first successful save. Mutations rewrite the corresponding file.

## Database schema

Create the PostgreSQL database and these tables before using DATABASE mode. The application opens connections when database operations run.

```sql
CREATE TABLE users (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    first_name VARCHAR NOT NULL,
    last_name VARCHAR NOT NULL
);

CREATE TABLE friendships (
    id1 BIGINT REFERENCES users(id) ON DELETE CASCADE,
    id2 BIGINT REFERENCES users(id) ON DELETE CASCADE,
    friends_from TIMESTAMP NOT NULL,
    PRIMARY KEY (id1, id2),
    CHECK (id1 < id2)
);
```

`FriendshipId` normalizes the endpoints into ascending order, so `(a, b)` and `(b, a)` identify the same friendship. The composite primary key prevents duplicate pairs; `CHECK (id1 < id2)` enforces the canonical order and excludes self-friendships. The foreign keys require both users to exist, and `ON DELETE CASCADE` removes related friendships when either user is deleted, including direct repository or database deletions.

User insertion omits the ID and uses `INSERT ... RETURNING id`. `UserDbRepository.save()` assigns that ID to the supplied `User`; `UserService.addUser()` returns it, and the console displays it.

## Getting started

### 1. Open the project directory

```powershell
Set-Location ReteaDeSocializare
```

On Unix/macOS, use `cd ReteaDeSocializare`.

### 2. Select Java 27

Install JDK 27 and configure `JAVA_HOME` and `PATH` to use it. Check the active Java version:

```powershell
java -version
.\gradlew.bat --version
```

The build requests a Java 27 toolchain. A separate Gradle installation is unnecessary; the wrapper downloads its configured distribution when needed. IntelliJ IDEA users can open the root Gradle project and select JDK 27 for Gradle and the project.

### 3. Prepare PostgreSQL for DATABASE mode

Ensure PostgreSQL is running and that the application database (for example, `socialnetwork`) already contains the [matching schema](#database-schema). Use a local database account with the permissions needed for table operations and identity generation. MEMORY and FILE do not require PostgreSQL.

### 4. Create the local configuration

Run from the repository root:

```powershell
Copy-Item src/main/resources/config.example.properties src/main/resources/config.properties
```

Unix/macOS equivalent:

```bash
cp src/main/resources/config.example.properties src/main/resources/config.properties
```

Copy only when creating the local file for the first time; preserve an existing local configuration. Edit it with your own settings:

```properties
repository.type=DATABASE
page.size=10

users.file=data/utilizatori.txt
friendships.file=data/prietenii.txt

db.url=jdbc:postgresql://localhost:5432/socialnetwork
db.user=<database_username>
db.password=<database_password>
```

Replace the placeholders locally. **`src/main/resources/config.properties` is Git-ignored and must remain uncommitted.** Do not put real credentials in documentation or JDBC URLs. DATABASE requires a nonblank URL and username and a present password property; an empty password is accepted if local authentication permits it.

DATABASE also requires `page.size` to be a positive integer. The example sets it to `10`. MEMORY and FILE ignore this setting.

### 5. Run the console

Keep the working directory at the repository root because configuration and relative data paths are resolved from there.

Windows PowerShell:

```powershell
.\gradlew.bat run --console=plain
```

Unix/macOS:

```bash
./gradlew run --console=plain
```

If the Unix wrapper lacks execute permission, run `chmod +x gradlew` first.

## Testing

Run the full suite from the repository root:

```powershell
.\gradlew.bat clean test --console=plain
```

Unix/macOS:

```bash
./gradlew clean test --console=plain
```

`PagingTest` covers request validation, large offsets, and page results. `ConsolePaginationTest` covers navigation, empty listings, and recovery when a page disappears. The service tests cover pagination delegation and validation, and `JdbcRepositoryContractTest` covers invalid requests and JDBC connection failures. The PostgreSQL integration suites cover ordering, page boundaries, and totals after records change.

Gradle writes the HTML report to `build/reports/tests/test/index.html` and JUnit XML to `build/test-results/test/`.

### PostgreSQL integration tests

Provision a **separate database named `socialnetwork_test`**, with the matching tables and constraints in its `public` schema. The integration tests use environment variables rather than application configuration:

| Variable | Value |
| --- | --- |
| `SOCIALNETWORK_TEST_DB_URL` | `jdbc:postgresql://localhost:5432/socialnetwork_test` |
| `SOCIALNETWORK_TEST_DB_USER` | Your dedicated test username |
| `SOCIALNETWORK_TEST_DB_PASSWORD` | Your test password |

Set these variables in the PowerShell session that launches Gradle.

```powershell
$env:SOCIALNETWORK_TEST_DB_URL = 'jdbc:postgresql://localhost:5432/socialnetwork_test'
$env:SOCIALNETWORK_TEST_DB_USER = '<test_username>'
$env:SOCIALNETWORK_TEST_DB_PASSWORD = '<test_password>'
.\gradlew.bat clean test --console=plain
```

Both integration classes have the `jdbc` tag and run as part of the normal test task. To rerun just those suites:

```powershell
.\gradlew.bat test --tests '*DbRepositoryIntegrationTest' --rerun-tasks --console=plain
```

The fixture skips integration tests if the URL or username is missing or blank, or if the password variable is unset. An empty password is accepted. Configured connection or schema errors fail tests. `JdbcTestSupport` applies these safeguards.

- Refuse URLs pointing outside `socialnetwork_test`, reject URL properties and embedded credentials, and verify `current_database()`.
- Use the existing `public` schema and leave identity sequences in place.
- Track test-created users and clean up their rows and associated friendships after each case. Identity sequences may advance, and forced termination can prevent cleanup.

Use an isolated test database without concurrent writes. Start with an empty `users` table to exercise the empty-database pagination case. That case skips if pre-existing users are present. The fixture preserves pre-existing data.

## SQL injection protection

JDBC repositories use `PreparedStatement` to bind values separately from the SQL. An integration test calls `UserService.addUser()` with the production `UserValidator`, verifies that SQL-like name text is stored and retrieved verbatim, and confirms that another user can still be saved and read. [UserDbRepositoryIntegrationTest.java](test/UserDbRepositoryIntegrationTest.java)

## Error handling

JDBC `SQLException`s are wrapped in `RepositoryException`, preserving the original exception as the cause. `JdbcErrors` categorizes failures by SQLState:

| SQLState | User-facing category |
| --- | --- |
| Class `08` | Database connection unavailable |
| Class `23` | Database constraint violation |
| Other or missing state | Database error |

JDBC error messages include the failed operation and omit raw driver details. The console handles invalid numbers, argument errors, repository errors, unsupported operations, and validation errors in the menu loop. Configuration and initial file-loading errors can propagate at startup.

## Design decisions and limitations

- `UserService` deletes friendships before deleting the user in every mode. Each deletion is a separate repository call, so a later failure can leave earlier deletions in place.
- `UserFileRepository` adds file-format checks with `validator.andThen(UserFileRepository::validateFileFormat)`.
- The DATABASE friendship duplicate check and insertion use separate connections. A concurrent duplicate can therefore surface as a primary-key constraint error.
- Longest-simple-path search can be expensive on large graphs. An I/O failure during a FILE rewrite can leave a partially written file even if the repository restores its in-memory state.

## Running a demonstration

### Console commands

| Option | Operation |
| ---: | --- |
| `1` | Add a user. DATABASE generates the ID, and FILE and MEMORY prompt for it |
| `2` | Delete user by ID |
| `3` | Add a friendship using two user IDs and the current time |
| `4` | Delete friendship using two user IDs |
| `5` | Display the number of communities |
| `6` | Display the most sociable community as user IDs, or report an empty network |
| `7` | List users by ID in DATABASE mode |
| `8` | List the friends of a selected user by ID in DATABASE mode |
| `0` | Exit |

### Lab 6 pagination

1. Use a dedicated demonstration database with the schema above. Set `repository.type=DATABASE` and `page.size=2` in the local configuration, then run the console.
2. On an empty database, add four users with option `1` and record the generated IDs. Choose `7`, press `N` to reach page 2, press `P` to return to page 1, then press `Q` to return to the menu.
3. Add a fifth user with `1`. List users again and press `N` twice to see `Page 3 of 3` with one row. Return with `Q`, delete the fifth user with `2`, and list users again to see two pages.
4. With option `3`, connect the second user to the first, third, and fourth users. Choose `8` and enter the second user's ID. The first page shows the first and third users in ID order. Press `N` to see the fourth user on the last page and `P` to go back.
5. Return with `Q` and remove the friendship to the fourth user with `4`. Option `8` now shows a single page for the second user. Enter the fourth user's ID with `8` to see the no-friends message.

### Lab 5 persistence and CRUD

1. Select DATABASE and start the console. Add at least three users with option `1` and record their displayed generated IDs.
2. Add friendships with option `3`, then use `5` and `6` to demonstrate community analysis. Use `4` and `2` to demonstrate relationship and user deletion with dedicated demonstration records.
3. Inspect saved rows in pgAdmin or psql, connected to the application database:

   ```sql
   SELECT id, first_name, last_name FROM users ORDER BY id;
   SELECT id1, id2, friends_from FROM friendships ORDER BY id1, id2;
   ```

4. Exit and restart. Run the PostgreSQL queries again and repeat community analysis to verify persistence. In DATABASE mode, options `7` and `8` also show persisted records.
5. Change `repository.type` to FILE, restart, and demonstrate persistence in the configured files with explicit IDs. Switch to MEMORY, restart, add records, and restart again to show that those records disappear. Each mode uses its own storage. Restore the intended mode afterward.
6. In DATABASE mode, add a user with an apostrophe in either name and use the read-only queries above to check that the name was saved verbatim. Clean up your demonstration records.
7. To demonstrate a connection failure, exit and temporarily point `db.url` to an unused local port. Restart in DATABASE mode and choose `5`. The console displays `Error: Database connection unavailable while retrieving users` and returns to the menu. Exit, restore the original URL, and restart.

## Earlier labs

Earlier labs introduced file persistence, generic repositories, validator composition, Stream API filtering, community analysis, and JDBC persistence. [Lab 5 testing notes](LAB5_TESTING.md)

Run the Lab 4 validator and filtering demo with `./gradlew run --args=--demo`, or `.\gradlew.bat run --args=--demo` in PowerShell. The demo uses sample data in memory and needs no local configuration.
