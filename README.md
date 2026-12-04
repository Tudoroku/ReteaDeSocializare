# MAP Lab 7 Social Network

A JavaFX desktop application for MAP (Advanced Programming Methods). Select a user to act as that account, browse their friends and received invitations, and accept or reject pending requests. The GUI reuses the Lab 6 PostgreSQL pagination and adds user CRUD and persistent request history.

[Lab 7 demonstration and defense](LAB7_DEMO.md) · [Lab 6 reference](https://github.com/Tudoroku/ReteaDeSocializare/blob/lab6/README.md) · [Earlier Romanian lab notes](readme.txt) · [Earlier JDBC test setup](LAB5_TESTING.md)

## Setup

Use JDK 27 and the Gradle 9.8.0 wrapper. The build uses the Course 9 OpenJFX plugin 0.1.0, JavaFX 21.0.5 with `javafx.controls` and `javafx.fxml`, PostgreSQL JDBC 42.7.7, and JUnit Jupiter 5.11.4. The source roots are still `src/`, `src/main/resources/`, and `test/`.

1. In pgAdmin, select your Lab 6 `socialnetwork` database, then open **Tools → Query Tool**. It needs the existing `users` and `friendships` tables. For a fresh database, create the [Lab 6 tables](#lab-6-schema-for-a-fresh-database) first.
2. In Query Tool, open [sql/lab7_friend_requests.sql](sql/lab7_friend_requests.sql) with **Open File**, then click **Execute** (F5). Check the **Messages** tab for a successful commit. Refresh **Schemas → public → Tables** and verify that `friend_requests` appears. The migration adds the request table and indexes while preserving Lab 6 data.
3. From the project root, copy the example and edit the local configuration.

   ```powershell
   if (-not (Test-Path src/main/resources/config.properties)) {
       Copy-Item src/main/resources/config.example.properties src/main/resources/config.properties
   }
   notepad src/main/resources/config.properties
   ```

   Use `repository.type=DATABASE`, a positive `page.size`, and the PostgreSQL settings for your Lab 6 database. Keep the local file private. Git and Gradle's packaged resources exclude it.

4. Start the GUI from the project root.

   ```powershell
   .\gradlew.bat run
   ```

   On Linux or macOS, use `./gradlew run`.

For earlier lab workflows, use `.\gradlew.bat runConsole` or `.\gradlew.bat runConsole --args=--demo` for the Lab 4 demonstration. The console retains MEMORY, FILE and DATABASE modes, filtering, and the community algorithms. Set `repository.type=MEMORY` for in-memory storage, or `repository.type=FILE` with `users.file` and `friendships.file` pointing to the existing data files.

### Lab 6 schema for a fresh database

Run this in the new database's Query Tool before applying the Lab 7 migration.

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

## How Lab 7 fits together

| Area | Implementation |
| --- | --- |
| Bootstrap | `app.Main` launches `StartApplication`. `RepositoryFactory` reads configuration once. `ServiceFactory` builds the shared repositories, validators, and services. |
| FXML and controllers | `FXMLLoader` constructs each controller and injects its controls. The launcher or parent controller injects services through setters after loading. Controllers call services, and repositories own JDBC. |
| Observer | User, friendship, and request services publish `SocialChange` after a successful write. `MainController` subscribes during injection, refreshes the affected service queries, updates each persistent `ObservableList` with `setAll`, and unsubscribes when the primary window closes. |
| SQL pagination | Users and friends each have an independent page cursor. The existing queries use deterministic ordering, a count, and `LIMIT` / `OFFSET`. Page size comes from `page.size`. The current page clamps after deletion. |
| Error handling | Owned `MessageAlert` dialogs provide specific validation, database, argument, and FXML errors. A refresh error after a committed write has its own message. |
| Module | `module-info.java` opens controllers to `javafx.fxml` and exports the startup package to `javafx.graphics`. Table columns use compiled lambdas against ordinary Java domain objects. |

Course 9's Cinema example supplies the launcher, FXML, factory, pagination, and shared-form patterns. Lab 7 uses the Observer extension described in the course notes to refresh tables, gets page size from configuration, adds the module descriptor, and handles explicit exception types in controllers. The existing Lab 6 PostgreSQL pagination and repository contracts drive both paginated tables.

## Friend-request lifecycle

`FriendRequest` is the assignment's `CererePrietenie`. The sender and recipient stay in their entered order. Sending persists a generated ID, the creation date, and `PENDING` status. The service validates both users, disallows self-requests and existing friendships, and checks for a pending request in either direction.

Only the recipient can respond, once. Rejecting persists `REJECTED` and allows another invitation later. Approving inserts one normalized `Friendship` and records `APPROVED` on the same JDBC connection and transaction. A request can still be found in the recipient's history after its response. Deleting either user cascades to associated invitations and friendships.

PostgreSQL's partial unique index reserves each unordered pair while a request is pending. When sending or approving, JDBC locks both user rows in ID order and rechecks the friendship. Approval also locks the pending request for the acting recipient. Rejection uses a conditional update. The service publishes the approval event after the transaction commits, so the main window can refresh both requests and friends.

## Tests and Javadoc

From the project root on Windows:

```powershell
.\gradlew.bat clean test --console=plain
.\gradlew.bat build --console=plain
.\gradlew.bat javadoc --console=plain
```

The regular test run skips PostgreSQL integration cases unless the dedicated `socialnetwork_test` database is configured. Create its [Lab 6 tables](#lab-6-schema-for-a-fresh-database), then apply [the Lab 7 migration](sql/lab7_friend_requests.sql) to that test database. Set the account and password in your shell.

```powershell
$env:SOCIALNETWORK_TEST_DB_URL = 'jdbc:postgresql://localhost:5432/socialnetwork_test'
$env:SOCIALNETWORK_TEST_DB_USER = '<test account>'
$env:SOCIALNETWORK_TEST_DB_PASSWORD = '<test password>'
.\gradlew.bat clean test --console=plain
```

The approval rollback case additionally uses `SOCIALNETWORK_TEST_DB_LIMITED_USER` and `SOCIALNETWORK_TEST_DB_LIMITED_PASSWORD`. On an isolated test instance, provision a separate login with SELECT on `users`, `friendships`, and `friend_requests`, INSERT on `friendships`, and column-level UPDATE on `users.first_name` and `friend_requests.date`. Keep UPDATE on `friend_requests.status` unavailable to that login. This allows the transaction's row locks and friendship insert, then makes PostgreSQL deny the approval update so the test can assert that the insert rolled back. The rollback case skips when the limited account is unavailable.
