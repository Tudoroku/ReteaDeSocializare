import domain.FriendshipId;
import domain.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import repository.FriendshipPagingRepository;
import repository.InMemoryFriendshipRepository;
import repository.InMemoryUserRepository;
import repository.file.FriendshipFileRepository;
import repository.file.UserFileRepository;
import service.FriendshipService;
import service.UserService;
import util.paging.Page;
import util.paging.Pageable;
import validation.UserValidator;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class FriendshipServiceTest {

    @Test
    void validatesSelectedUserAndDelegatesThroughTheFriendPaginationContract() {
        var users = new InMemoryUserRepository();
        users.save(new User(4L, "Alice", "Brown"));
        Pageable request = new Pageable(1, 3);
        var expected = new Page<>(List.of(new User(9L, "Bob", "Smith")), 4);

        class PagedFriends extends InMemoryFriendshipRepository implements FriendshipPagingRepository {
            @Override
            public Page<User> findFriendsOnPage(Long userId, Pageable pageable) {
                assertEquals(4L, userId);
                assertSame(request, pageable);
                return expected;
            }
        }

        var service = new FriendshipService(users, new PagedFriends());
        assertTrue(service.supportsFriendPagination());
        assertThrows(IllegalArgumentException.class, () -> service.getFriendsOnPage(null, request));
        assertThrows(IllegalArgumentException.class, () -> service.getFriendsOnPage(0L, request));
        assertThrows(IllegalArgumentException.class, () -> service.getFriendsOnPage(8L, request));
        assertThrows(IllegalArgumentException.class, () -> service.getFriendsOnPage(4L, null));
        assertSame(expected, service.getFriendsOnPage(4L, request));
    }

    @Test
    void memoryDoesNotSupportFriendPagination() {
        var service = new FriendshipService(new InMemoryUserRepository(), new InMemoryFriendshipRepository());
        assertFalse(service.supportsFriendPagination());
        assertThrows(UnsupportedOperationException.class, () -> service.getFriendsOnPage(1L, new Pageable(0, 2)));
    }

    @Test
    void fileRepositoriesDoNotExposePagination(@TempDir Path directory) {
        var validator = new UserValidator();
        var users = new UserFileRepository(directory.resolve("users.txt").toString(), validator);
        var friends = new FriendshipFileRepository(directory.resolve("friendships.txt").toString(), f -> {});
        var userService = new UserService(users, validator, friends);
        var friendshipService = new FriendshipService(users, friends);
        var request = new Pageable(0, 2);

        assertFalse(userService.supportsUserPagination());
        assertFalse(friendshipService.supportsFriendPagination());
        assertThrows(UnsupportedOperationException.class, () -> userService.getUsersOnPage(request));
        assertThrows(UnsupportedOperationException.class, () -> friendshipService.getFriendsOnPage(1L, request));
    }

    @Test
    void testAddFriendship()
    {
        var userRepo = new InMemoryUserRepository();
        var friendshipRepo = new InMemoryFriendshipRepository();
        var service = new FriendshipService(userRepo, friendshipRepo);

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

        userRepo.save(user1);
        userRepo.save(user2);

        // Test valid friendship
        assertDoesNotThrow(new Executable()
        {
            @Override
            public void execute()
            {
                service.addFriendship(1L, 2L);
            }
        });

        assertTrue(
                friendshipRepo.findOne(new FriendshipId(1L, 2L)).isPresent()
        );

        // Test duplicate friendship with reversed IDs
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            @Override
            public void execute()
            {
                service.addFriendship(2L, 1L);
            }
        });

        // Test friendship with nonexistent user
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            @Override
            public void execute()
            {
                service.addFriendship(1L, 99L);
            }
        });

        assertTrue(
                friendshipRepo.findOne(new FriendshipId(1L, 99L)).isEmpty()
        );

        // Test friendship with same user
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            @Override
            public void execute()
            {
                service.addFriendship(1L, 1L);
            }
        });

        // Test null ID
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            @Override
            public void execute()
            {
                service.addFriendship(null, 2L);
            }
        });

        // Test that original friendship still exists
        assertTrue(
                friendshipRepo.findOne(new FriendshipId(1L, 2L)).isPresent()
        );
    }

    @Test
    void testDeleteFriendship()
    {
        var userRepo = new InMemoryUserRepository();
        var friendshipRepo = new InMemoryFriendshipRepository();
        var service = new FriendshipService(userRepo, friendshipRepo);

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

        userRepo.save(user1);
        userRepo.save(user2);

        service.addFriendship(1L, 2L);

        // Test delete existing friendship with reversed IDs
        assertDoesNotThrow(new Executable()
        {
            @Override
            public void execute()
            {
                service.deleteFriendship(2L, 1L);
            }
        });

        assertTrue(
                friendshipRepo.findOne(new FriendshipId(1L, 2L)).isEmpty()
        );

        // Test delete nonexistent friendship
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            @Override
            public void execute()
            {
                service.deleteFriendship(1L, 2L);
            }
        });

        // Test delete with invalid IDs
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            @Override
            public void execute()
            {
                service.deleteFriendship(1L, 1L);
            }
        });

        // Verify users were not deleted
        assertTrue(userRepo.findOne(1L).isPresent());
        assertTrue(userRepo.findOne(2L).isPresent());
    }
}
