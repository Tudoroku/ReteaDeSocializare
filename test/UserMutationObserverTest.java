import domain.User;
import org.junit.jupiter.api.Test;
import repository.InMemoryFriendshipRepository;
import repository.InMemoryUserRepository;
import repository.RepositoryException;
import service.FriendshipService;
import service.UserService;
import utils.observer.ObservableService;
import utils.observer.SocialChange;
import validation.UserValidator;
import validation.ValidationException;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class UserMutationObserverTest {
    @Test
    void persistsReplacementAndNotifiesAfterEachUserMutation() {
        var users = new InMemoryUserRepository();
        var service = new UserService(users, new UserValidator(), new InMemoryFriendshipRepository());
        var changes = new ArrayList<SocialChange>();
        service.addObserver(event -> {
            switch (event) {
                case USER_ADDED -> assertEquals("Initial", users.findOne(7L).orElseThrow().getLastName());
                case USER_UPDATED -> assertEquals("Updated", users.findOne(7L).orElseThrow().getLastName());
                case USER_DELETED -> assertTrue(users.findOne(7L).isEmpty());
                default -> fail("Unexpected event: " + event);
            }
            changes.add(event);
        });

        assertEquals(7L, service.addUser(new User(7L, "Ana", "Initial")));
        service.updateUser(new User(7L, "Ana Maria", "Updated"));
        var result = users.findOne(7L).orElseThrow();
        assertEquals(7L, result.getId());
        assertEquals("Ana Maria", result.getFirstName());
        assertEquals("Updated", result.getLastName());
        service.deleteUser(7L);
        assertTrue(users.findOne(7L).isEmpty());
        assertEquals(List.of(SocialChange.USER_ADDED, SocialChange.USER_UPDATED, SocialChange.USER_DELETED), changes);
    }

    @Test
    void failingSubscriberIsReportedWithoutChangingMutationOrLaterDelivery() {
        var users = new InMemoryUserRepository();
        var service = new UserService(users, new UserValidator(), new InMemoryFriendshipRepository());
        var received = new ArrayList<SocialChange>();
        var diagnostics = new ArrayList<LogRecord>();
        var logger = Logger.getLogger(ObservableService.class.getName());
        var handler = new Handler() {
            @Override public void publish(LogRecord record) { diagnostics.add(record); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        service.addObserver(event -> { throw new IllegalStateException("Refresh failed"); });
        service.addObserver(received::add);
        logger.addHandler(handler);
        try {
            assertEquals(7L, service.addUser(new User(7L, "Ana", "Stored")));
        } finally {
            logger.removeHandler(handler);
        }
        assertEquals("Stored", users.findOne(7L).orElseThrow().getLastName());
        assertEquals(List.of(SocialChange.USER_ADDED), received);
        var diagnostic = diagnostics.getFirst();
        assertEquals(1, diagnostics.size());
        assertNull(diagnostic.getThrown(), "Diagnostics omit the stack trace");
        assertEquals(SocialChange.USER_ADDED, diagnostic.getParameters()[0]);
        assertTrue(diagnostic.getParameters()[1].toString().contains("Refresh failed"));
    }

    @Test
    void publishesNothingForInvalidUnknownOrUnpersistedData() {
        var users = new InMemoryUserRepository() {
            @Override
            public java.util.Optional<User> update(User user) {
                if (user.getId() == 1) {
                    throw new RepositoryException("Simulated persistence failure", null);
                }
                return super.update(user);
            }
        };
        users.save(new User(1L, "Ana", "Initial"));
        var service = new UserService(users, new UserValidator(), new InMemoryFriendshipRepository());
        var changes = new ArrayList<SocialChange>();
        service.addObserver(changes::add);

        assertThrows(ValidationException.class, () -> service.updateUser(new User(1L, " ", "User")));
        assertThrows(ValidationException.class, () -> service.updateUser(new User(0L, "Ana", "User")));
        assertThrows(IllegalArgumentException.class, () -> service.updateUser(new User("Ana", "User")));
        assertThrows(IllegalArgumentException.class, () -> service.updateUser(new User(2L, "Ana", "User")));
        assertThrows(RepositoryException.class, () -> service.updateUser(new User(1L, "Ana", "User")));
        assertTrue(changes.isEmpty());
        assertEquals("Initial", users.findOne(1L).orElseThrow().getLastName());
    }

    @Test
    void legacyFriendshipMutationsAlsoPublishOnlyOnSuccess() {
        var users = new InMemoryUserRepository();
        users.save(new User(1L, "Ana", "Initial"));
        users.save(new User(2L, "Mihai", "User"));
        var service = new FriendshipService(users, new InMemoryFriendshipRepository());
        var changes = new ArrayList<SocialChange>();
        service.addObserver(changes::add);

        assertThrows(IllegalArgumentException.class, () -> service.addFriendship(1L, 3L));
        service.addFriendship(1L, 2L);
        service.getFriendshipsOf(1L);
        assertThrows(IllegalArgumentException.class, () -> service.addFriendship(2L, 1L));
        service.deleteFriendship(2L, 1L);
        assertThrows(IllegalArgumentException.class, () -> service.deleteFriendship(1L, 2L));
        assertEquals(List.of(SocialChange.FRIENDSHIP_ADDED, SocialChange.FRIENDSHIP_DELETED), changes);
    }
}
