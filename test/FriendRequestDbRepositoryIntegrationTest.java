import domain.FriendRequest;
import domain.FriendRequestStatus;
import domain.FriendshipId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import repository.RepositoryException;
import repository.db.FriendRequestDbRepository;
import repository.db.FriendshipDbRepository;
import service.CommunityService;
import service.FriendRequestService;
import service.FriendshipService;
import service.UserService;
import util.paging.Pageable;
import utils.observer.SocialChange;
import validation.FriendshipValidator;
import validation.UserValidator;
import ui.ConsoleUI;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@Tag("jdbc")
class FriendRequestDbRepositoryIntegrationTest extends JdbcTestSupport {
    private static final LocalDateTime DATE = LocalDateTime.of(2026, 12, 4, 10, 30, 45, 123_456_000);
    private final List<Long> requestIds = new ArrayList<>();
    private FriendRequestDbRepository requests;
    private FriendshipDbRepository friendships;
    private FriendRequestService service;
    private String workflowName;

    @BeforeEach
    void configureRepositories() {
        requests = new FriendRequestDbRepository(url, username, password);
        friendships = new FriendshipDbRepository(new FriendshipValidator(users), url, username, password);
        service = new FriendRequestService(users, friendships, requests);
        workflowName = "lab7_" + UUID.randomUUID().toString().replace("-", "");
    }

    @AfterEach
    void removeOwnedRequests() {
        requestIds.forEach(requests::delete);
    }

    @Test
    void assignsIdentityAndPreservesCrudContractDateAndStatus() {
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        var original = save(sender, recipient, FriendRequestStatus.PENDING, DATE);
        Long id = original.getId();
        assertTrue(id > 0);
        var stored = requests.findOne(id).orElseThrow();
        assertEquals(id, stored.getId());
        assertEquals(sender, stored.getFromId());
        assertEquals(recipient, stored.getToId());
        assertEquals(FriendRequestStatus.PENDING, stored.getStatus());
        assertEquals(DATE, stored.getDate());

        var replacement = new FriendRequest(id, sender, recipient, FriendRequestStatus.REJECTED, DATE);
        assertTrue(requests.update(replacement).isEmpty());
        assertEquals(FriendRequestStatus.REJECTED, requests.findOne(id).orElseThrow().getStatus());
        assertEquals(DATE, requests.delete(id).orElseThrow().getDate());
        assertTrue(requests.findOne(id).isEmpty());
        assertTrue(requests.delete(id).isEmpty());
        assertSame(replacement, requests.update(replacement).orElseThrow());
    }

    @Test
    void queriesOnlyOneRecipientInNewestFirstOrderWithIdTieBreak() {
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        Long other = createUser().getId();
        Long old = save(sender, recipient, FriendRequestStatus.REJECTED, DATE.minusDays(1)).getId();
        Long first = save(sender, recipient, FriendRequestStatus.PENDING, DATE).getId();
        service.acceptRequest(first, recipient);
        Long second = save(other, recipient, FriendRequestStatus.PENDING, DATE).getId();
        save(recipient, other, FriendRequestStatus.REJECTED, DATE.plusDays(1));

        assertEquals(List.of(second, first, old),
                requests.findReceived(recipient).stream().map(FriendRequest::getId).toList());
        assertTrue(requests.findAll().stream().anyMatch(row -> row.getId().equals(first)));
        assertTrue(requests.hasPending(new FriendshipId(recipient, other)));
        assertFalse(requests.hasPending(new FriendshipId(recipient, sender)));
    }

    @Test
    void indexRejectsDuplicatesInBothDirectionsAndAllowsRetryAfterRejection() throws SQLException {
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        var original = save(sender, recipient, FriendRequestStatus.PENDING, DATE);

        for (Long[] pair : List.of(new Long[]{sender, recipient}, new Long[]{recipient, sender})) {
            try (var connection = connection();
                 var insert = connection.prepareStatement("INSERT INTO friend_requests (from_id, to_id) VALUES (?, ?)")) {
                insert.setLong(1, pair[0]);
                insert.setLong(2, pair[1]);
                assertEquals("23505", assertThrows(SQLException.class, insert::executeUpdate).getSQLState());
            }
        }
        assertFalse(requests.rejectPending(original.getId(), sender));
        assertTrue(requests.rejectPending(original.getId(), recipient));
        assertFalse(requests.rejectPending(original.getId(), recipient));
        var retry = save(recipient, sender, FriendRequestStatus.PENDING, DATE);
        assertNotEquals(original.getId(), retry.getId());
        assertEquals(FriendRequestStatus.REJECTED, requests.findOne(original.getId()).orElseThrow().getStatus());
        assertTrue(friendships.findOne(new FriendshipId(sender, recipient)).isEmpty());
    }

    @Test
    void foreignKeysRejectMissingUsersAndCascadeForEitherEndpoint() {
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        Long missing = missingUserId();
        for (Long[] pair : List.of(new Long[]{sender, missing}, new Long[]{missing, recipient})) {
            var invalid = new FriendRequest(null, pair[0], pair[1], FriendRequestStatus.PENDING, DATE);
            var failure = assertThrows(RepositoryException.class, () -> requests.save(invalid));
            assertEquals("23503", ((SQLException) failure.getCause()).getSQLState());
            assertNull(invalid.getId());
        }

        Long first = save(sender, recipient, FriendRequestStatus.PENDING, DATE).getId();
        Long second = save(recipient, sender, FriendRequestStatus.REJECTED, DATE).getId();
        var userService = new UserService(users, new UserValidator(), friendships);
        userService.deleteUser(sender);
        assertTrue(requests.findOne(first).isEmpty());
        assertTrue(requests.findOne(second).isEmpty());
    }

    @Test
    void approvalIsVisibleFromBothUsersAndKeepsOriginalRequestDate() {
        Long recipient = createUser().getId();
        Long sender = createUser().getId();
        var changes = new ArrayList<SocialChange>();
        service.addObserver(event -> {
            if (event == SocialChange.FRIEND_REQUEST_APPROVED) {
                var stored = requests.findReceived(recipient).getFirst();
                assertEquals(FriendRequestStatus.APPROVED, stored.getStatus());
                assertTrue(friendships.findOne(new FriendshipId(sender, recipient)).isPresent());
            }
            changes.add(event);
        });
        Long id = send(sender, recipient);
        var date = requests.findOne(id).orElseThrow().getDate();
        assertTrue(friendships.findOne(new FriendshipId(sender, recipient)).isEmpty());

        service.acceptRequest(id, recipient);

        var stored = requests.findOne(id).orElseThrow();
        assertEquals(FriendRequestStatus.APPROVED, stored.getStatus());
        assertEquals(date, stored.getDate());
        var friendship = friendships.findOne(new FriendshipId(sender, recipient)).orElseThrow();
        assertFalse(friendship.getCreatedAt().isBefore(date));
        var friendService = new FriendshipService(users, friendships);
        assertEquals(sender, friendService.getFriendsOnPage(recipient, new Pageable(0, 1))
                .elementsOnPage().getFirst().getId());
        assertEquals(recipient, friendService.getFriendsOnPage(sender, new Pageable(0, 1))
                .elementsOnPage().getFirst().getId());
        assertThrows(IllegalArgumentException.class, () -> service.rejectRequest(id, recipient));
        assertEquals(List.of(SocialChange.FRIEND_REQUEST_SENT, SocialChange.FRIEND_REQUEST_APPROVED), changes);
    }

    @Test
    void competingApprovalsProduceOneFriendshipAndOneNotification() throws Exception {
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        Long id = send(sender, recipient);
        var competingService = gatedService(username, password);
        var changes = new ConcurrentLinkedQueue<SocialChange>();
        competingService.addObserver(changes::add);
        var results = compete("LOCK TABLE friend_requests IN EXCLUSIVE MODE",
                () -> tryResponse(() -> competingService.acceptRequest(id, recipient)),
                () -> tryResponse(() -> competingService.acceptRequest(id, recipient)));
        assertNotEquals(results.getFirst(), results.getLast());
        assertEquals(List.of(SocialChange.FRIEND_REQUEST_APPROVED), List.copyOf(changes));
        assertEquals(FriendRequestStatus.APPROVED, requests.findOne(id).orElseThrow().getStatus());
        assertEquals(1, new FriendshipService(users, friendships)
                .getFriendsOnPage(recipient, new Pageable(0, 1)).totalNumberOfElements());
    }

    @Test
    void acceptAndRejectCompeteForTheSamePendingRow() throws Exception {
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        Long id = send(sender, recipient);
        var competingService = gatedService(username, password);
        var changes = new ConcurrentLinkedQueue<SocialChange>();
        competingService.addObserver(changes::add);
        var results = compete("LOCK TABLE friend_requests IN EXCLUSIVE MODE",
                () -> tryResponse(() -> competingService.acceptRequest(id, recipient)),
                () -> tryResponse(() -> competingService.rejectRequest(id, recipient)));
        assertNotEquals(results.getFirst(), results.getLast());
        boolean approved = results.getFirst();
        assertEquals(approved ? FriendRequestStatus.APPROVED : FriendRequestStatus.REJECTED,
                requests.findOne(id).orElseThrow().getStatus());
        assertEquals(approved, friendships.findOne(new FriendshipId(sender, recipient)).isPresent());
        assertEquals(List.of(approved ? SocialChange.FRIEND_REQUEST_APPROVED : SocialChange.FRIEND_REQUEST_REJECTED),
                List.copyOf(changes));
    }

    @Test
    void simultaneousOppositeInvitationsPersistOnePendingRequest() throws Exception {
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        var competingService = gatedService(username, password);
        var changes = new ConcurrentLinkedQueue<SocialChange>();
        competingService.addObserver(changes::add);
        var results = compete("LOCK TABLE friend_requests IN SHARE MODE",
                () -> trySend(competingService, sender, recipient),
                () -> trySend(competingService, recipient, sender));
        assertNotEquals(results.getFirst().isPresent(), results.getLast().isPresent());
        boolean firstWon = results.getFirst().isPresent();
        Long id = results.stream().flatMap(Optional::stream).findFirst().orElseThrow();
        var stored = requests.findOne(id).orElseThrow();
        assertEquals(firstWon ? sender : recipient, stored.getFromId());
        assertEquals(firstWon ? recipient : sender, stored.getToId());
        assertEquals(FriendRequestStatus.PENDING, stored.getStatus());
        assertEquals(List.of(id), requests.findReceived(stored.getToId()).stream().map(FriendRequest::getId).toList());
        assertTrue(requests.findReceived(stored.getFromId()).isEmpty());
        assertTrue(friendships.findOne(new FriendshipId(sender, recipient)).isEmpty());
        assertEquals(List.of(SocialChange.FRIEND_REQUEST_SENT), List.copyOf(changes));
    }

    @Test
    void databaseConsoleCannotCreateFriendshipWhileInvitationIsBeingSent() throws Exception {
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        var pair = new FriendshipId(sender, recipient);
        var competingService = gatedService(username, password);
        var friendshipService = new FriendshipService(users, friendships);
        var userService = new UserService(users, new UserValidator(), friendships);

        Long id;
        try (var worker = Executors.newSingleThreadExecutor();
             var gate = lockTable("LOCK TABLE friend_requests IN SHARE MODE")) {
            var sending = worker.submit(() -> competingService.sendRequest(sender, recipient));
            awaitBlocked(1, "INSERT INTO friend_requests");
            var output = runConsole(friendshipService, userService);
            assertTrue(output.contains("Use the JavaFX friend-request workflow"), output);
            assertFalse(output.contains("3. Add friendship"), output);
            assertThrows(UnsupportedOperationException.class, () -> friendshipService.addFriendship(sender, recipient));
            assertTrue(friendships.findOne(pair).isEmpty());
            gate.commit();
            id = sending.get(5, TimeUnit.SECONDS);
        }
        assertEquals(FriendRequestStatus.PENDING, requests.findOne(id).orElseThrow().getStatus());
        assertTrue(friendships.findOne(pair).isEmpty());
        service.acceptRequest(id, recipient);
        for (Long userId : List.of(sender, recipient)) {
            var page = friendshipService.getFriendsOnPage(userId, new Pageable(0, 1));
            assertEquals(1, page.totalNumberOfElements());
            assertEquals(userId.equals(sender) ? recipient : sender, page.elementsOnPage().getFirst().getId());
        }
        var alreadyFriends = assertThrows(IllegalArgumentException.class, () -> service.sendRequest(recipient, sender));
        assertTrue(alreadyFriends.getMessage().contains("already friends"));
        assertFalse(requests.hasPending(pair));
    }

    @Test
    void lockTimeoutDuringApprovalRollsBackAndPublishesNoSuccess() throws SQLException {
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        Long id = send(sender, recipient);
        var changes = new ArrayList<SocialChange>();
        service.addObserver(changes::add);
        try (var gate = lockTable("LOCK TABLE friend_requests IN SHARE MODE")) {
            var failure = assertThrows(RepositoryException.class, () -> service.acceptRequest(id, recipient));
            assertEquals("55P03", ((SQLException) failure.getCause()).getSQLState());
            assertTrue(failure.getMessage().contains("Database is busy while approving friend request"));
            gate.rollback();
        }
        assertEquals(FriendRequestStatus.PENDING, requests.findOne(id).orElseThrow().getStatus());
        assertTrue(friendships.findOne(new FriendshipId(sender, recipient)).isEmpty());
        assertTrue(changes.isEmpty());
    }

    @Test
    void failedStatusWriteRollsBackInsertedFriendshipAndPublishesNoSuccess() throws Exception {
        String limitedUser = System.getenv("SOCIALNETWORK_TEST_DB_LIMITED_USER");
        String limitedPassword = System.getenv("SOCIALNETWORK_TEST_DB_LIMITED_PASSWORD");
        assumeTrue(limitedUser != null && !limitedUser.isBlank() && limitedPassword != null,
                "Rollback case requires a restricted account on the dedicated test database");
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        Long id = send(sender, recipient);
        var restrictedService = gatedService(limitedUser, limitedPassword);
        var changes = new ArrayList<SocialChange>();
        restrictedService.addObserver(changes::add);

        String deniedStatusWrite;
        try (var connection = DriverManager.getConnection(url, limitedUser, limitedPassword);
             var statement = connection.prepareStatement("""
                     SELECT has_table_privilege('friendships', 'INSERT'),
                            has_column_privilege('friend_requests', 'date', 'UPDATE'),
                            has_column_privilege('friend_requests', 'status', 'UPDATE'),
                            has_column_privilege('users', 'first_name', 'UPDATE'),
                            has_table_privilege('friend_requests', 'SELECT'),
                            has_table_privilege('friendships', 'SELECT'),
                            has_table_privilege('users', 'SELECT')
                     """);
             var row = statement.executeQuery()) {
            assertTrue(row.next());
            assertTrue(row.getBoolean(1), "The friendship insert must be allowed");
            assertTrue(row.getBoolean(2), "The request row lock must be allowed");
            assertFalse(row.getBoolean(3), "The approval status write must be denied");
            assertTrue(row.getBoolean(4), "The user row locks must be allowed");
            assertTrue(row.getBoolean(5) && row.getBoolean(6) && row.getBoolean(7), "All reads must be allowed");
            try (var update = connection.prepareStatement("UPDATE friend_requests SET status = 'APPROVED' WHERE false")) {
                var denied = assertThrows(SQLException.class, update::executeUpdate);
                assertEquals("42501", denied.getSQLState());
                deniedStatusWrite = denied.getMessage();
            }
        }
        try (var worker = Executors.newSingleThreadExecutor();
             var gate = lockTable("LOCK TABLE friendships IN SHARE MODE")) {
            var approval = worker.submit(() -> assertThrows(RepositoryException.class,
                    () -> restrictedService.acceptRequest(id, recipient)));
            // This table lock allows reads and can only block the friendship write in this workflow.
            try (var monitor = DriverManager.getConnection(url, limitedUser, limitedPassword)) {
                awaitBlocked(monitor, 1, "INSERT INTO friendships");
            }
            gate.commit();
            var failure = (SQLException) approval.get(5, TimeUnit.SECONDS).getCause();
            assertEquals("42501", failure.getSQLState());
            assertEquals(deniedStatusWrite, failure.getMessage());
        }

        assertEquals(FriendRequestStatus.PENDING, requests.findOne(id).orElseThrow().getStatus());
        assertTrue(friendships.findOne(new FriendshipId(sender, recipient)).isEmpty());
        assertTrue(changes.isEmpty());
    }

    private boolean tryResponse(Runnable response) {
        try {
            response.run();
            return true;
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("processed") || e.getMessage().contains("no longer"),
                    e::getMessage);
            return false;
        }
    }

    private Optional<Long> trySend(FriendRequestService requestService, Long sender, Long recipient) {
        try {
            return Optional.of(requestService.sendRequest(sender, recipient));
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("pending request already exists"), e::getMessage);
            return Optional.empty();
        }
    }

    private FriendRequestService gatedService(String user, String secret) {
        // The lock gate provides synchronization. Allow extra time for the test to observe it.
        String gatedUrl = url + "&ApplicationName=" + workflowName
                + "&options=-c%20lock_timeout%3D12s%20-c%20statement_timeout%3D14s&socketTimeout=16";
        return new FriendRequestService(users, friendships, new FriendRequestDbRepository(gatedUrl, user, secret));
    }

    private <T> List<T> compete(String lock, Callable<T> first, Callable<T> second) throws Exception {
        try (var workers = Executors.newFixedThreadPool(2); var gate = lockTable(lock)) {
            var one = workers.submit(first);
            var two = workers.submit(second);
            awaitBlocked(2, "");
            gate.commit();
            return List.of(one.get(5, TimeUnit.SECONDS), two.get(5, TimeUnit.SECONDS));
        }
    }

    private Connection lockTable(String sql) throws SQLException {
        var gate = connection();
        try (var statement = gate.createStatement()) {
            gate.setAutoCommit(false);
            statement.execute(sql);
            return gate;
        } catch (SQLException e) {
            gate.close();
            throw e;
        }
    }

    private void awaitBlocked(int count, String queryPrefix) throws SQLException {
        try (var monitor = connection()) {
            awaitBlocked(monitor, count, queryPrefix);
        }
    }

    private void awaitBlocked(Connection monitor, int count, String queryPrefix) throws SQLException {
        try (var statement = monitor.prepareStatement("""
                     SELECT count(*) FROM pg_stat_activity
                     WHERE datname = current_database() AND application_name = ?
                          AND wait_event_type = 'Lock' AND query LIKE ?
                     """)) {
            statement.setString(1, workflowName);
            statement.setString(2, queryPrefix + "%");
            long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            do {
                try (var rows = statement.executeQuery()) {
                    if (rows.next() && rows.getInt(1) == count) {
                        return;
                    }
                }
                LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
            } while (System.nanoTime() < deadline);
        }
        fail("Expected " + count + " workflow connection(s) waiting on PostgreSQL locks: " + queryPrefix);
    }

    private String runConsole(FriendshipService friendshipService, UserService userService) {
        var input = System.in;
        var output = System.out;
        var captured = new ByteArrayOutputStream();
        try (var capture = new PrintStream(captured, true, StandardCharsets.UTF_8)) {
            System.setIn(new ByteArrayInputStream("3\n0\n".getBytes(StandardCharsets.UTF_8)));
            System.setOut(capture);
            new ConsoleUI(new CommunityService(users, friendships), friendshipService, userService,
                    OptionalInt.of(1)).start();
        } finally {
            System.setIn(input);
            System.setOut(output);
        }
        return captured.toString(StandardCharsets.UTF_8);
    }

    private Long send(Long sender, Long recipient) {
        Long id = service.sendRequest(sender, recipient);
        requestIds.add(id);
        return id;
    }

    private FriendRequest save(Long sender, Long recipient, FriendRequestStatus status, LocalDateTime date) {
        var request = new FriendRequest(null, sender, recipient, status, date);
        requests.save(request);
        requestIds.add(request.getId());
        return request;
    }
}
