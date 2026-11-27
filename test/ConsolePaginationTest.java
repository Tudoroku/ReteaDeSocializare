import domain.User;
import org.junit.jupiter.api.Test;
import repository.FriendshipPagingRepository;
import repository.InMemoryFriendshipRepository;
import repository.InMemoryUserRepository;
import repository.UserPagingRepository;
import repository.UserRepository;
import service.CommunityService;
import service.FriendshipService;
import service.UserService;
import ui.ConsoleUI;
import util.paging.Page;
import util.paging.Pageable;
import validation.UserValidator;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class ConsolePaginationTest {
    @Test
    void navigatesExactPageMultipleWithoutRequestingPagesPastEitherBoundary() {
        var requests = new ArrayList<Pageable>();
        var users = new PagedUsers(request -> {
            requests.add(request);
            return switch (request.pageNumber()) {
                case 0 -> new Page<>(List.of(new User(1L, "Alice", "Brown"), new User(2L, "Bob", "Smith")), 4);
                case 1 -> new Page<>(List.of(new User(3L, "Carol", "Young"), new User(4L, "Dan", "King")), 4);
                default -> fail("Requested a page outside the available range");
            };
        });

        String output = runConsole("7\np\n?\nn\nn\np\nq\n0\n", users, new InMemoryFriendshipRepository());

        assertEquals(List.of(0, 0, 0, 1, 1, 0), requests.stream().map(Pageable::pageNumber).toList());
        assertTrue(requests.stream().allMatch(request -> request.pageSize() == 2));
        assertTrue(output.contains("1 - Alice Brown"));
        assertTrue(output.contains("3 - Carol Young"));
        assertTrue(output.contains("Page 1 of 2"));
        assertTrue(output.contains("Page 2 of 2"));
        assertTrue(output.contains("No previous page available."));
        assertTrue(output.contains("No next page available."));
        assertTrue(output.contains("Invalid page command!"));
    }

    @Test
    void returnsToTheLastAvailablePageAfterDeletion() {
        var pageNumbers = new ArrayList<Integer>();
        var users = new PagedUsers(request -> {
            pageNumbers.add(request.pageNumber());
            return switch (pageNumbers.size()) {
                case 1 -> new Page<>(List.of(new User(1L, "Alice", "Brown"), new User(2L, "Bob", "Smith")), 3);
                case 2 -> new Page<>(List.of(), 2);
                default -> new Page<>(List.of(new User(1L, "Alice", "Brown"), new User(2L, "Bob", "Smith")), 2);
            };
        });

        String output = runConsole("7\nn\n", users, new InMemoryFriendshipRepository());

        assertEquals(List.of(0, 1, 0), pageNumbers);
        assertTrue(output.contains("Page 1 of 2"));
        assertTrue(output.contains("Page 1 of 1"));
        assertFalse(output.contains("Page 2 of"));
        assertTrue(output.contains("Goodbye!"));
    }

    @Test
    void validatesFriendSelectionAndDisplaysEmptyListsWithoutPageNumbers() {
        var users = new PagedUsers(request -> new Page<>(List.of(), 0));
        users.save(new User(1L, "Alice", "Brown"));

        class PagedFriends extends InMemoryFriendshipRepository implements FriendshipPagingRepository {
            @Override
            public Page<User> findFriendsOnPage(Long userId, Pageable request) {
                assertEquals(1L, userId);
                assertEquals(new Pageable(0, 2), request);
                return new Page<>(List.of(), 0);
            }
        }

        String emptyUsers = runConsole("7\n0\n", new PagedUsers(request -> new Page<>(List.of(), 0)),
                new InMemoryFriendshipRepository());
        assertTrue(emptyUsers.contains("No users found."));
        assertFalse(emptyUsers.contains("Page 1 of"));

        String output = runConsole("8\nbad\n8\n-1\n8\n999\n8\n1\n8\n", users, new PagedFriends());
        assertTrue(output.contains("Invalid number!"));
        assertTrue(output.contains("User ID must be positive."));
        assertTrue(output.contains("User with ID 999 does not exist."));
        assertTrue(output.contains("This user has no friends."));
        assertFalse(output.contains("Page 1 of"));
        assertTrue(output.contains("Goodbye!"));
    }

    @Test
    void hidesPaginationMenuEntriesWhenRepositoriesLackTheCapabilities() {
        String output = runConsole("7\n8\n0\n", new InMemoryUserRepository(), new InMemoryFriendshipRepository());
        assertFalse(output.contains("7. List users"));
        assertFalse(output.contains("8. List friends"));
        assertTrue(output.contains("User pagination is unavailable"));
        assertTrue(output.contains("Friend pagination is unavailable"));
    }

    private static class PagedUsers extends InMemoryUserRepository implements UserPagingRepository {
        private final Function<Pageable, Page<User>> load;

        PagedUsers(Function<Pageable, Page<User>> load) {
            this.load = load;
        }

        @Override
        public Page<User> findAllOnPage(Pageable request) {
            return load.apply(request);
        }
    }

    private static String runConsole(String commands, UserRepository users, InMemoryFriendshipRepository friendships) {
        var originalIn = System.in;
        var originalOut = System.out;
        var output = new ByteArrayOutputStream();
        try (var printStream = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setIn(new ByteArrayInputStream(commands.getBytes(StandardCharsets.UTF_8)));
            System.setOut(printStream);
            var service = new UserService(users, new UserValidator(), friendships);
            new ConsoleUI(new CommunityService(users, friendships), new FriendshipService(users, friendships), service,
                    OptionalInt.of(2)).start();
        } finally {
            System.setIn(originalIn);
            System.setOut(originalOut);
        }
        return output.toString(StandardCharsets.UTF_8);
    }
}
