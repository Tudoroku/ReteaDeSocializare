import static org.junit.jupiter.api.Assertions.*;

import domain.Friendship;
import domain.FriendshipId;
import domain.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import repository.FriendshipRepository;
import repository.InMemoryFriendshipRepository;
import repository.InMemoryUserRepository;
import repository.UserPagingRepository;
import service.UserService;
import util.paging.Page;
import util.paging.Pageable;
import validation.UserValidator;
import validation.ValidationException;

import java.util.List;

public class UserServiceTest {
    @Test
    void delegatesPaginationThroughTheCapabilityInterface() {
        Pageable request = new Pageable(1, 2);
        var expected = new Page<>(List.of(new User(5L, "Alice", "Brown")), 3);
        class PagedUsers extends InMemoryUserRepository implements UserPagingRepository {
            @Override
            public Page<User> findAllOnPage(Pageable pageable) {
                assertSame(request, pageable);
                return expected;
            }
        }
        var service = new UserService(new PagedUsers(), new UserValidator(), new InMemoryFriendshipRepository());
        assertTrue(service.supportsUserPagination());
        assertFalse(service.generatesUserIds());
        assertSame(expected, service.getUsersOnPage(request));
    }


    @Test
    void memoryAcceptsNamesWithFileDelimitersThroughProductionValidation() {
        var repo = new InMemoryUserRepository();
        var service = new UserService(repo, new UserValidator(), new InMemoryFriendshipRepository());
        User user = new User(1L, "'); DROP TABLE users; --", "Last\nOther\rName");
        assertEquals(1L, service.addUser(user));
        User stored = repo.findOne(1L).orElseThrow();
        assertEquals(user.getFirstName(), stored.getFirstName());
        assertEquals(user.getLastName(), stored.getLastName());
    }

    @Test
    void testAddUser()
    {
        var repo = new InMemoryUserRepository();
        var validator = new UserValidator();
        var friendshipRepo = new InMemoryFriendshipRepository();
        var service = new UserService(repo, validator, friendshipRepo);

        //Test valid User
        User chris = new User(
                1L,
                "Chris",
                "Popescu"
        );

        assertFalse(service.generatesUserIds());
        assertEquals(1L, service.addUser(chris));
        assertSame(chris, repo.findOne(1L).orElseThrow());

        //Test Invalid User
        User stacy = new User(
                2L,
                "     ",
                "Popescu"
        );

        var snapshot = repo.findAll();

        assertThrows(ValidationException.class, new Executable()
        {
            @Override
            public void execute()
            {
                service.addUser(stacy);
            }
        });

        assertEquals(snapshot, repo.findAll());

        User bernard = new User(
                1L,
                "Bernard",
                "Popescu"
        );

        assertThrows(IllegalArgumentException.class, new Executable()
        {
            @Override
            public void execute()
            {
                service.addUser(bernard);
            }
        });
        assertSame(chris, repo.findOne(1L).orElseThrow());
    }

    @Test
    void testAddUserReturnsGeneratedId()
    {
        var repo = new InMemoryUserRepository() {
            @Override
            public boolean generatesIds() {
                return true;
            }

            @Override
            public void save(User user) {
                assertNull(user.getId());
                user.setId(42L);
                super.save(user);
            }
        };
        var service = new UserService(repo, new UserValidator(), new InMemoryFriendshipRepository());
        User user = new User("Ana", "Popescu");

        assertTrue(service.generatesUserIds());
        assertFalse(service.supportsUserPagination());
        assertThrows(UnsupportedOperationException.class, () -> service.getUsersOnPage(new Pageable(0, 1)));
        assertNull(user.getId());
        assertEquals(42L, service.addUser(user));
        assertEquals(42L, user.getId());
        assertSame(user, repo.findOne(42L).orElseThrow());
    }

    @Test
    void testInvalidNamesDoNotChangeRepository()
    {
        var repo = new InMemoryUserRepository();
        var validator = new UserValidator();
        var friendshipRepo = new InMemoryFriendshipRepository();
        var service = new UserService(repo, validator, friendshipRepo);

        User existingUser = new User(1L, "Chris", "Popescu");
        service.addUser(existingUser);
        var snapshot = repo.findAll();

        User[] invalidUsers = {
                new User(2L, null, "Popescu"),
                new User(2L, "", "Popescu"),
                new User(2L, " \t\n ", "Popescu"),
                new User(2L, "Stacy", null),
                new User(2L, "Stacy", ""),
                new User(2L, "Stacy", " \t\n ")
        };

        for(User user : invalidUsers)
        {
            assertThrows(ValidationException.class, new Executable()
            {
                @Override
                public void execute()
                {
                    service.addUser(user);
                }
            });
            assertEquals(snapshot, repo.findAll());
            assertSame(existingUser, repo.findOne(1L).orElseThrow());
            assertTrue(repo.findOne(2L).isEmpty());
        }
    }

    @Test
    void testDeleteUser()
    {
        var repo = new InMemoryUserRepository();
        var validator = new UserValidator();
        var friendshipRepo = new InMemoryFriendshipRepository();
        var service = new UserService(repo, validator, friendshipRepo);

        User user1 = new User(
                1L,
                "Chris",
                "Popescu"
        );

        User user2 = new User(
                2L,
                "Stacy",
                "Popescu"
        );

        User user3 = new User(
                3L,
                "Bernard",
                "Popescu"
        );

        // Salvare utilizatori
        service.addUser(user1);
        service.addUser(user2);
        service.addUser(user3);

        // Salvare prietenii
        friendshipRepo.save(new Friendship(1L, 2L));
        friendshipRepo.save(new Friendship(1L, 3L));
        friendshipRepo.save(new Friendship(2L, 3L));

        // Test delete existing user
        assertDoesNotThrow(new Executable()
        {
            @Override
            public void execute()
            {
                service.deleteUser(1L);
            }
        });

        // Verificare utilizator sters
        assertTrue(repo.findOne(1L).isEmpty());

        // Verificare prietenii sterse
        assertTrue(
                friendshipRepo.findOne(new FriendshipId(1L, 2L)).isEmpty()
        );

        assertTrue(
                friendshipRepo.findOne(new FriendshipId(1L, 3L)).isEmpty()
        );

        // Verificare prietenie ramasa
        assertTrue(
                friendshipRepo.findOne(new FriendshipId(2L, 3L)).isPresent()
        );

        // Verificare utilizatori ramasi
        assertSame(user2, repo.findOne(2L).orElseThrow());
        assertSame(user3, repo.findOne(3L).orElseThrow());

        // Test delete nonexistent user
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            @Override
            public void execute()
            {
                service.deleteUser(99L);
            }
        });
    }

}
