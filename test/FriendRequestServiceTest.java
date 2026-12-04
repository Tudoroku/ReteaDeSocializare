import domain.FriendRequest;
import domain.FriendRequestStatus;
import domain.Friendship;
import domain.FriendshipId;
import domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repository.FriendRequestRepository;
import repository.InMemoryFriendshipRepository;
import repository.InMemoryUserRepository;
import repository.RepositoryException;
import service.FriendRequestService;
import utils.observer.SocialChange;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class FriendRequestServiceTest {
    private final InMemoryUserRepository users = new InMemoryUserRepository();
    private final InMemoryFriendshipRepository friendships = new InMemoryFriendshipRepository();
    private final Requests requests = new Requests();
    private final FriendRequestService service = new FriendRequestService(users, friendships, requests);
    private final List<SocialChange> changes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        for (long id = 1; id <= 3; id++) {
            users.save(new User(id, "Test", "User"));
        }
        service.addObserver(changes::add);
    }

    @Test
    void sendsPendingWithoutCreatingFriendshipAndBlocksBothDuplicateDirections() {
        Long id = service.sendRequest(1L, 2L);
        assertTrue(id > 0);
        FriendRequest request = service.getReceivedRequests(2L).getFirst();
        assertEquals(id, request.getId());
        assertEquals(1L, request.getFromId());
        assertEquals(2L, request.getToId());
        assertEquals(FriendRequestStatus.PENDING, request.getStatus());
        assertNotNull(request.getDate());
        assertTrue(service.getReceivedRequests(1L).isEmpty());
        assertTrue(friendships.findOne(new FriendshipId(1L, 2L)).isEmpty());
        invalid("pending", () -> service.sendRequest(1L, 2L));
        invalid("pending", () -> service.sendRequest(2L, 1L));
        assertEquals(List.of(SocialChange.FRIEND_REQUEST_SENT), changes);
    }

    @Test
    void rejectsInvalidMissingOrIdenticalUsersAndExistingFriendships() {
        for (Long invalid : java.util.Arrays.asList(null, 0L, -5L)) {
            invalid("positive", () -> service.sendRequest(invalid, 2L));
            invalid("positive", () -> service.sendRequest(1L, invalid));
        }
        invalid("Sender", () -> service.sendRequest(99L, 2L));
        invalid("Recipient", () -> service.sendRequest(1L, 99L));
        invalid("yourself", () -> service.sendRequest(1L, 1L));
        friendships.save(new Friendship(2L, 1L));
        invalid("already friends", () -> service.sendRequest(1L, 2L));
        invalid("already friends", () -> service.sendRequest(2L, 1L));
        assertTrue(changes.isEmpty());
        assertTrue(requests.findAll().isEmpty());
    }

    @Test
    void approvesOnlyForRecipientExactlyOnceAndPreservesDate() {
        Long id = service.sendRequest(3L, 1L);
        var original = requests.findOne(id).orElseThrow();
        for (long other : new long[]{2, 3}) {
            invalid("Only the recipient", () -> service.acceptRequest(id, other));
            invalid("Only the recipient", () -> service.rejectRequest(id, other));
        }
        invalid("positive", () -> service.acceptRequest(null, 1L));
        invalid("positive", () -> service.rejectRequest(id, 0L));
        invalid("Acting user", () -> service.acceptRequest(id, 99L));
        invalid("does not exist", () -> service.acceptRequest(99L, 1L));

        service.acceptRequest(id, 1L);

        var approved = requests.findOne(id).orElseThrow();
        assertEquals(original.getDate(), approved.getDate());
        assertEquals(FriendRequestStatus.APPROVED, approved.getStatus());
        assertEquals(new FriendshipId(1L, 3L), friendships.findAll().iterator().next().getId());
        assertEquals(1, countFriendships());
        invalid("processed", () -> service.acceptRequest(id, 1L));
        invalid("processed", () -> service.rejectRequest(id, 1L));
        invalid("already friends", () -> service.sendRequest(1L, 3L));
        assertEquals(List.of(SocialChange.FRIEND_REQUEST_SENT, SocialChange.FRIEND_REQUEST_APPROVED), changes);
    }

    @Test
    void rejectionKeepsHistoryAndAllowsANewRequest() {
        Long rejectedId = service.sendRequest(1L, 2L);
        var date = requests.findOne(rejectedId).orElseThrow().getDate();
        service.rejectRequest(rejectedId, 2L);
        invalid("processed", () -> service.acceptRequest(rejectedId, 2L));
        invalid("processed", () -> service.rejectRequest(rejectedId, 2L));
        Long newId = service.sendRequest(1L, 2L);
        assertNotEquals(rejectedId, newId);
        assertEquals(0, countFriendships());
        var history = service.getReceivedRequests(2L);
        assertEquals(List.of(FriendRequestStatus.PENDING, FriendRequestStatus.REJECTED),
                history.stream().map(FriendRequest::getStatus).toList());
        assertEquals(date, history.getLast().getDate());
        assertEquals(List.of(SocialChange.FRIEND_REQUEST_SENT, SocialChange.FRIEND_REQUEST_REJECTED,
                SocialChange.FRIEND_REQUEST_SENT), changes);
    }

    @Test
    void refusesApprovalIfAFriendshipWasCreatedWhileRequestWasPending() {
        Long id = service.sendRequest(1L, 2L);
        friendships.save(new Friendship(1L, 2L));
        invalid("already friends", () -> service.acceptRequest(id, 2L));
        assertEquals(FriendRequestStatus.PENDING, requests.findOne(id).orElseThrow().getStatus());
        assertEquals(List.of(SocialChange.FRIEND_REQUEST_SENT), changes);
    }

    @Test
    void reportsAlreadyProcessedIfAnotherApprovalCommitsBetweenServiceChecks() {
        Long id = service.sendRequest(1L, 2L);
        var competingApproval = new InMemoryFriendshipRepository() {
            @Override
            public Optional<Friendship> findOne(FriendshipId pair) {
                var existing = new Friendship(pair.firstId(), pair.secondId());
                requests.approvePending(id, 2L, existing);
                return Optional.of(existing);
            }
        };
        var competingService = new FriendRequestService(users, competingApproval, requests);
        competingService.addObserver(changes::add);
        invalid("already been processed", () -> competingService.acceptRequest(id, 2L));
        assertEquals(List.of(SocialChange.FRIEND_REQUEST_SENT), changes);
    }

    @Test
    void failedOrStalePersistenceDoesNotPublishSuccess() {
        requests.failWrites = true;
        assertThrows(RepositoryException.class, () -> service.sendRequest(1L, 2L));
        assertTrue(changes.isEmpty());
        requests.failWrites = false;
        Long id = service.sendRequest(1L, 2L);

        requests.failWrites = true;
        assertThrows(RepositoryException.class, () -> service.acceptRequest(id, 2L));
        assertThrows(RepositoryException.class, () -> service.rejectRequest(id, 2L));
        requests.failWrites = false;
        requests.stale = true;
        invalid("no longer", () -> service.acceptRequest(id, 2L));
        invalid("no longer", () -> service.rejectRequest(id, 2L));
        assertEquals(FriendRequestStatus.PENDING, requests.findOne(id).orElseThrow().getStatus());
        assertEquals(List.of(SocialChange.FRIEND_REQUEST_SENT), changes);
    }

    @Test
    void subscribesEachObserverOnceAndPublishesAfterPersistence() {
        List<FriendRequestStatus> statuses = new ArrayList<>();
        utils.observer.Observer<SocialChange> observer = event ->
                statuses.add(requests.findAll().getFirst().getStatus());
        service.addObserver(observer);
        service.addObserver(observer);
        Long id = service.sendRequest(1L, 2L);
        service.acceptRequest(id, 2L);
        service.removeObserver(observer);
        service.sendRequest(1L, 3L);
        assertEquals(List.of(FriendRequestStatus.PENDING, FriendRequestStatus.APPROVED), statuses);
        assertEquals(3, changes.size());
    }

    private long countFriendships() {
        return java.util.stream.StreamSupport.stream(friendships.findAll().spliterator(), false).count();
    }

    private static void invalid(String message, Runnable operation) {
        assertTrue(assertThrows(IllegalArgumentException.class, operation::run).getMessage().contains(message));
    }

    /** In-memory workflow contract for service unit tests. PostgreSQL behavior is tested separately. */
    private final class Requests implements FriendRequestRepository {
        private final Map<Long, FriendRequest> rows = new LinkedHashMap<>();
        private long nextId = 1;
        private boolean failWrites;
        private boolean stale;

        @Override public Optional<FriendRequest> findOne(Long id) {
            return Optional.ofNullable(rows.get(id));
        }

        @Override public List<FriendRequest> findAll() {
            return List.copyOf(rows.values());
        }

        @Override public void save(FriendRequest request) {
            if (failWrites) {
                throw new RepositoryException("Simulated persistence failure", null);
            }
            request.assignId(nextId++);
            rows.put(request.getId(), request);
        }

        @Override public Optional<FriendRequest> delete(Long id) {
            return Optional.ofNullable(rows.remove(id));
        }

        @Override public Optional<FriendRequest> update(FriendRequest request) {
            return rows.replace(request.getId(), request) == null ? Optional.of(request) : Optional.empty();
        }

        @Override public List<FriendRequest> findReceived(Long recipientId) {
            return rows.values().stream().filter(row -> row.getToId().equals(recipientId))
                    .sorted(Comparator.comparing(FriendRequest::getDate)
                            .thenComparing(FriendRequest::getId).reversed()).toList();
        }

        @Override public boolean hasPending(FriendshipId pair) {
            return rows.values().stream().anyMatch(row -> row.getStatus() == FriendRequestStatus.PENDING
                    && new FriendshipId(row.getFromId(), row.getToId()).equals(pair));
        }

        @Override public void savePending(FriendRequest request) {
            save(request);
        }

        @Override public boolean approvePending(Long requestId, Long recipientId, Friendship friendship) {
            var request = pending(requestId, recipientId);
            if (request.isEmpty() || !friendship.getId().equals(
                    new FriendshipId(request.get().getFromId(), request.get().getToId()))) {
                return false;
            }
            friendships.save(friendship);
            transition(request.get(), FriendRequestStatus.APPROVED);
            return true;
        }

        @Override public boolean rejectPending(Long requestId, Long recipientId) {
            var request = pending(requestId, recipientId);
            request.ifPresent(row -> transition(row, FriendRequestStatus.REJECTED));
            return request.isPresent();
        }

        private Optional<FriendRequest> pending(Long id, Long recipientId) {
            if (failWrites) {
                throw new RepositoryException("Simulated persistence failure", null);
            }
            if (stale) {
                return Optional.empty();
            }
            return findOne(id).filter(row -> row.getToId().equals(recipientId)
                    && row.getStatus() == FriendRequestStatus.PENDING);
        }

        private void transition(FriendRequest request, FriendRequestStatus status) {
            update(new FriendRequest(request.getId(), request.getFromId(), request.getToId(), status, request.getDate()));
        }
    }
}
