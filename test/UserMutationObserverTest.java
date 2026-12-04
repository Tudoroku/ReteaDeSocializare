import domain.User;
import org.junit.jupiter.api.Test;
import repository.InMemoryFriendshipRepository;
import repository.InMemoryUserRepository;
import repository.RepositoryException;
import service.FriendshipService;
import service.UserService;
import utils.observer.SocialChange;
import validation.UserValidator;
import validation.ValidationException;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UserMutationObserverTest {
    @Test
    void persistsReplacementAndNotifiesAfterEachUserMutation() {
        var users = new InMemoryUserRepository();
        var service = new UserService(users, new UserValidator(), new InMemoryFriendshipRepository());
        var changes = new ArrayList<SocialChange>();
        service.addObserver(changes::add);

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
