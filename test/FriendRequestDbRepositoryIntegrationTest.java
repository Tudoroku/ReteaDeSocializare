import domain.FriendRequest;
import domain.FriendRequestStatus;
import domain.FriendshipId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repository.RepositoryException;
import repository.db.FriendRequestDbRepository;
import repository.db.FriendshipDbRepository;
import service.FriendRequestService;
import service.FriendshipService;
import service.UserService;
import util.paging.Pageable;
import utils.observer.SocialChange;
import validation.FriendshipValidator;
import validation.UserValidator;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FriendRequestDbRepositoryIntegrationTest extends JdbcTestSupport {
    private static final LocalDateTime DATE = LocalDateTime.of(2026, 12, 4, 10, 30, 45, 123_456_000);
    private final List<Long> requestIds = new ArrayList<>();
    private FriendRequestDbRepository requests;
    private FriendshipDbRepository friendships;
    private FriendRequestService service;

    @BeforeEach
    void configureRepositories() {
        requests = new FriendRequestDbRepository(url, username, password);
        friendships = new FriendshipDbRepository(new FriendshipValidator(users), url, username, password);
        service = new FriendRequestService(users, friendships, requests);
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
        Long first = save(sender, recipient, FriendRequestStatus.APPROVED, DATE).getId();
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
        service.addObserver(changes::add);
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
        var approvals = new AtomicInteger();
        service.addObserver(event -> approvals.incrementAndGet());
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> tryApproval(start, id, recipient));
            var second = workers.submit(() -> tryApproval(start, id, recipient));
            start.countDown();
            assertNotEquals(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        }
        assertEquals(1, approvals.get());
        assertEquals(FriendRequestStatus.APPROVED, requests.findOne(id).orElseThrow().getStatus());
        assertEquals(1, new FriendshipService(users, friendships)
                .getFriendsOnPage(recipient, new Pageable(0, 1)).totalNumberOfElements());
    }

    @Test
    void failedStatusWriteRollsBackInsertedFriendshipAndPublishesNoSuccess() throws SQLException {
        String limitedUser = System.getenv("SOCIALNETWORK_TEST_DB_LIMITED_USER");
        String limitedPassword = System.getenv("SOCIALNETWORK_TEST_DB_LIMITED_PASSWORD");
        assumeTrue(limitedUser != null && !limitedUser.isBlank() && limitedPassword != null,
                "Rollback case requires a restricted account on the dedicated test database");
        Long sender = createUser().getId();
        Long recipient = createUser().getId();
        Long id = send(sender, recipient);
        var restricted = new FriendRequestDbRepository(url, limitedUser, limitedPassword);
        var restrictedService = new FriendRequestService(users, friendships, restricted);
        var changes = new ArrayList<SocialChange>();
        restrictedService.addObserver(changes::add);

        try (var connection = java.sql.DriverManager.getConnection(url, limitedUser, limitedPassword);
             var statement = connection.prepareStatement("""
                     SELECT has_table_privilege('friendships', 'INSERT'),
                            has_column_privilege('friend_requests', 'date', 'UPDATE'),
                            has_column_privilege('friend_requests', 'status', 'UPDATE'),
                            has_column_privilege('users', 'first_name', 'UPDATE')
                     """);
             var row = statement.executeQuery()) {
            assertTrue(row.next());
            assertTrue(row.getBoolean(1), "The friendship insert must be allowed");
            assertTrue(row.getBoolean(2), "The request row lock must be allowed");
            assertFalse(row.getBoolean(3), "The approval status write must be denied");
            assertTrue(row.getBoolean(4), "The user row locks must be allowed");
        }
        var failure = assertThrows(RepositoryException.class, () -> restrictedService.acceptRequest(id, recipient));
        assertEquals("42501", ((SQLException) failure.getCause()).getSQLState());

        assertEquals(FriendRequestStatus.PENDING, requests.findOne(id).orElseThrow().getStatus());
        assertTrue(friendships.findOne(new FriendshipId(sender, recipient)).isEmpty());
        assertTrue(changes.isEmpty());
    }

    private boolean tryApproval(CountDownLatch start, Long id, Long recipient) throws InterruptedException {
        start.await();
        try {
            service.acceptRequest(id, recipient);
            return true;
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("processed") || e.getMessage().contains("no longer"),
                    e::getMessage);
            return false;
        }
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
