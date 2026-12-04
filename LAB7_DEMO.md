# MAP Lab 7 demonstration

Use a disposable demonstration database with the Lab 6 tables and the Lab 7 migration. Set `page.size=2` or `3` to make pagination visible. Launch the application with `.\gradlew.bat run`. Note the IDs of three demonstration users A, B and C as you create them.

## Request scenarios

1. **Approve A → B.** Select A in Users, open **Send friend request**, enter B's ID, and send. A's friend list stays empty with respect to B. Select B, select A's `PENDING` request, and click **Accept**. Check the `APPROVED` status and A's row in B's friend table. Select A again and check for B.
2. **Reject A → C.** Select A and send to C's ID. Select C and reject A's pending request. Check the `REJECTED` history row and that C has no friendship with A.
3. **Refuse duplicates.** Send B → C and leave it pending. Try B → C again, then try C → B from C's account. Both attempts should show the specific pending-request error. Check that C has only one pending request from B. Also try sending to the current user's own ID or entering a malformed ID.

A recipient may reject or accept a selected pending row. Completed rows stay visible and have both response buttons disabled. Run the pgAdmin queries below before deleting the demonstration users so all three statuses are present.

```sql
SELECT id, from_id, to_id, status, date
FROM friend_requests
ORDER BY id;

SELECT id1, id2, friends_from
FROM friendships
ORDER BY id1, id2;
```

## User CRUD and pagination

1. **Add and validate.** Open **Add user** and click **Save** with a blank name. Correct the fields in the same form and save. Observe the generated ID and any change to the page total.
2. **Edit.** Select a user and open **Edit user**. Change a name and save. The same ID remains selected and the displayed name updates through Observer. Open the form again and cancel an unsaved change.
3. **Browse.** Navigate user pages and select different accounts. Check that the selected user's friends and inbox load, the friend cursor starts at page one, and an empty friend list says `Pagina 0 din 0`. To demonstrate multiple friend pages with page size 2, approve at least three requests involving the same user. The two sets of navigation buttons control separate queries.
4. **Delete.** Add a temporary user alone on the final user page. Select it, click **Delete user**, and cancel. Repeat and confirm. Verify the table returns to the preceding page, the page count falls, and account-specific actions are disabled. After checking the demonstration statuses, delete one of A, B, or C and rerun the SQL to check the foreign-key cascades.

## What to show during the defense

| Rubric | Evidence to show |
| --- | --- |
| JavaFX configuration (1) | `build.gradle.kts`, `module-info.java`, three view files, and GUI startup through `app.Main`. |
| MVC and Observer (2.5) | `StartApplication`, `ServiceFactory` and `RepositoryFactory` wire shared dependencies. `MainController` refreshes service results after changes and detaches on close. |
| Persistent requests (3) | `FriendRequest`, `FriendRequestStatus`, the SQL migration, `FriendRequestDbRepository`, and `FriendRequestService`. Show the authorization/duplicate failures, both outcomes, and both endpoints' friend lists. |
| User CRUD GUI (1.5) | Both modes of the same form, preservation of identity on edit, confirmation on deletion, and updated page totals. |
| Exceptions (1) | Blank name, malformed ID, and duplicate request alerts. Show the explicit exception handling and the shared `MessageAlert` utility. |
| Javadoc and demonstration (1) | Run `.\gradlew.bat javadoc`, open `build/docs/javadoc/index.html`, and show the approved, rejected, and duplicate scenarios plus the SQL results. |

## How to explain the code

- **MVC and injection.** FXML describes the controls and names their handlers. `FXMLLoader` constructs the controller, populates `@FXML` fields, then calls `initialize()` so the controller can attach its lists and bindings. `StartApplication` obtains that instance and calls `setServices`. The edit form follows the same pattern with `setService(service, user)`, where a null user opens Add mode. `RepositoryFactory` chooses the storage implementations and `ServiceFactory` builds the shared services. JDBC belongs in the model's persistence layer.
- **Three observable mechanisms.** JavaFX properties drive button state and the current-user label from the selected rows. Each `ObservableList` tells its table when rows change. The custom Observer tells the controller when a service has persisted a change. The controller queries that service and updates the list. An edit therefore refreshes the table through `SocialChange.USER_UPDATED`, and one approval event refreshes both friends and requests.
- **Pagination.** `Pageable` supplies a zero-based index and configured size. The Lab 6 repositories count rows and return the requested slice from PostgreSQL using `LIMIT` and `OFFSET`. `PageCursor` uses that total for labels and navigation. Deleting the only row on the last page causes a query for the preceding page.
- **Authorization and persistence.** The GUI simulates a current account. The service rejects a response unless that account is the recipient and the request is pending. `FriendRequestDbRepository` rechecks those conditions during approval using a row lock. Its generic `update` follows the Lab 6 contract where an empty `Optional` means success and an optional containing the replacement means the row was absent. `findOne` and `delete` use an empty optional for an absent row.
- **Transaction and constraints.** Approval locks the two users and the request, inserts the normalized friendship, updates the status, and commits both writes. A failed write rolls back the transaction. The database enforces foreign keys and uniqueness even when service checks race, while the service can identify the mistaken action and give a specific message.
- **Course 9 comparison.** Lab 7 uses the same launcher and modal FXML form structure as Cinema. It uses the proposed Observer extension to refresh persisted rows, a Java module for the required FXML access, the existing database pagination with configurable page size, and explicit error handling. The social-network approval operation adds a two-write transaction.
