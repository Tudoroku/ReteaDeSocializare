package ui;

import domain.User;
import repository.RepositoryException;
import service.CommunityService;
import service.FriendshipService;
import service.UserService;
import util.paging.Page;
import util.paging.Pageable;
import validation.ValidationException;

import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Scanner;
import java.util.function.Function;

/**
 * Runs a text menu on standard input and output, delegating operations to services.
 * The scanner is created with the instance and is not closed by this class.
 */
public class ConsoleUI implements UI{
    private final CommunityService communityService;
    private final FriendshipService friendshipService;
    private final UserService userService;
    private final OptionalInt pageSize;
    private final Scanner scanner = new Scanner(System.in);

    /**
     * Creates the console with its original, non-paginated menu.
     * @param communityService the service for community queries
     * @param friendshipService the service for friendship creation and deletion
     * @param userService the service for user creation and deletion
     */
    public ConsoleUI(CommunityService communityService, FriendshipService friendshipService, UserService userService) {
        this(communityService, friendshipService, userService, OptionalInt.empty());
    }

    /**
     * Creates the console with a configured page size for supported listings.
     *
     * @param communityService the service for community queries
     * @param friendshipService the service for friendship operations
     * @param userService the service for user operations
     * @param pageSize the positive page size, or empty to disable paginated listings
     * @throws NullPointerException if the page size option is null
     * @throws IllegalArgumentException if a supplied page size is non-positive
     */
    public ConsoleUI(CommunityService communityService, FriendshipService friendshipService, UserService userService,
                     OptionalInt pageSize) {
        this.communityService = communityService;
        this.friendshipService = friendshipService;
        this.userService = userService;
        this.pageSize = Objects.requireNonNull(pageSize);
        if (pageSize.isPresent() && pageSize.getAsInt() <= 0) {
            throw new IllegalArgumentException("Page size must be positive.");
        }
    }

    /**
     * {@inheritDoc}
     * Displays the menu repeatedly until command zero or end-of-input at the
     * command prompt, then prints a farewell. Number-format, argument, repository,
     * unsupported-operation and validation errors inside the loop are printed and
     * interaction continues. Unknown commands print a message. Other unchecked
     * errors propagate; end-of-input while entering operation fields is not caught.
     * @throws java.util.NoSuchElementException if input ends while an operation reads a field
     * @throws IllegalStateException if the scanner has been closed
     * @throws NullPointerException if a selected operation requires a null service
     */
    @Override
    public void start()
    {
        boolean running = true;

        while(running)
        {
            drawMenu();

            try
            {
                if(!scanner.hasNextLine())
                {
                    break;
                }

                int command = Integer.parseInt(scanner.nextLine().trim());

                if(command == 0)
                {
                    running = false;
                }
                else
                {
                    handleCommand(command);
                }
            }
            catch(NumberFormatException e)
            {
                System.out.println("Invalid number!");
            }
            catch(IllegalArgumentException | RepositoryException | UnsupportedOperationException |
                    ValidationException e)
            {
                System.out.println("Error: " + e.getMessage());
            }
        }

        System.out.println("Goodbye!");
    }

    private void drawMenu() {
        System.out.println("========== SOCIAL NETWORK ==========\n");
        System.out.println("1. Add user");
        System.out.println("2. Delete user");
        if (friendshipService.allowsDirectCreation()) {
            System.out.println("3. Add friendship");
        }
        System.out.println("4. Delete friendship");
        System.out.println("5. Number of communities");
        System.out.println("6. Most sociable community");
        if (canListUsers()) {
            System.out.println("7. List users");
        }
        if (canListFriends()) {
            System.out.println("8. List friends of a user");
        }
        System.out.println();
        System.out.println("0. Exit");
        System.out.println();
        System.out.println("Choose an option: ");
    }

    private void handleCommand(int command)
    {
        switch(command)
        {
            case 1:
                addUser();
                break;
            case 2:
                deleteUser();
                break;
            case 3:
                if (!friendshipService.allowsDirectCreation()) {
                    System.out.println("Use the JavaFX friend-request workflow to create database friendships.");
                    break;
                }
                addFriendship();
                break;
            case 4:
                deleteFriendship();
                break;
            case 5:
                showNumberOfCommunities();
                break;
            case 6:
                showMostSociableCommunity();
                break;
            case 7:
                if (canListUsers()) {
                    showPages("USERS", "No users found.", userService::getUsersOnPage);
                } else {
                    System.out.println("User pagination is unavailable in this storage mode.");
                }
                break;
            case 8:
                if (canListFriends()) {
                    listFriends();
                } else {
                    System.out.println("Friend pagination is unavailable in this storage mode.");
                }
                break;

            default:
                System.out.println("Invalid command!");
                break;
        }
    }

    /** @return whether the page size and user pagination capability are available */
    private boolean canListUsers() {
        return pageSize.isPresent() && userService.supportsUserPagination();
    }

    /** @return whether the page size and friend pagination capability are available */
    private boolean canListFriends() {
        return pageSize.isPresent() && friendshipService.supportsFriendPagination();
    }

    /**
     * Prompts for a user ID and opens the friend listing for that user.
     *
     * @throws IllegalArgumentException if the input is invalid or the user does not exist
     */
    private void listFriends() {
        System.out.print("User ID: ");
        if (!scanner.hasNextLine()) {
            return;
        }

        long userId = Long.parseLong(scanner.nextLine().trim());
        showPages("FRIENDS OF USER " + userId, "This user has no friends.",
                pageable -> friendshipService.getFriendsOnPage(userId, pageable));
    }

    /**
     * Displays pages and handles navigation until the listing is empty or the visitor leaves it.
     *
     * @param title the listing heading
     * @param emptyMessage the message shown when there are no matches
     * @param loadPage the service call that supplies the requested page
     */
    private void showPages(String title, String emptyMessage, Function<Pageable, Page<User>> loadPage) {
        int size = pageSize.orElseThrow();
        int pageNumber = 0;

        while (true) {
            Page<User> page = loadPage.apply(new Pageable(pageNumber, size));
            long total = page.totalNumberOfElements();
            if (total == 0) {
                System.out.println("\n========== " + title + " ==========\n");
                System.out.println(emptyMessage);
                return;
            }

            long totalPages = 1 + (total - 1) / size;
            if (pageNumber >= totalPages) {
                // A deletion can remove the page between navigation requests.
                pageNumber = Math.toIntExact(totalPages - 1);
                continue;
            }

            System.out.println("\n========== " + title + " ==========\n");
            page.elementsOnPage().forEach(user ->
                    System.out.println(
                            user.getId() + " - " +
                                    user.getFirstName() + " " +
                                    user.getLastName()
                    )
            );
            long displayedPage = (long) pageNumber + 1;
            System.out.println("\nPage " + displayedPage + " of " + totalPages + "\n");

            boolean canGoNext = displayedPage < totalPages && pageNumber < Integer.MAX_VALUE;
            if (canGoNext) {
                System.out.println("[N] Next page");
            }
            if (pageNumber > 0) {
                System.out.println("[P] Previous page");
            }
            System.out.println("[Q] Back to main menu");
            if (!scanner.hasNextLine()) {
                return;
            }

            switch (scanner.nextLine().trim().toUpperCase(Locale.ROOT)) {
                case "N" -> {
                    if (canGoNext) {
                        pageNumber++;
                    } else {
                        System.out.println("No next page available.");
                    }
                }
                case "P" -> {
                    if (pageNumber > 0) {
                        pageNumber--;
                    } else {
                        System.out.println("No previous page available.");
                    }
                }
                case "Q" -> {
                    return;
                }
                default -> System.out.println("Invalid page command!");
            }
        }
    }

    private void addUser() {
        Long id = null;

        if (!userService.generatesUserIds()) {
            System.out.print("User ID: ");
            id = Long.parseLong(scanner.nextLine().trim());
        }

        System.out.print("First name: ");
        String firstName = scanner.nextLine().trim();

        System.out.print("Last name: ");
        String lastName = scanner.nextLine().trim();

        User user = new User(id, firstName, lastName);

        Long savedId = userService.addUser(user);

        System.out.println("User added successfully! ID: " + savedId);
    }

    private void deleteUser()
    {
        System.out.print("User ID: ");
        Long id = Long.parseLong(scanner.nextLine().trim());

        userService.deleteUser(id);

        System.out.println("User deleted successfully!");
    }

    private void addFriendship()
    {
        System.out.print("First user ID: ");
        Long id1 = Long.parseLong(scanner.nextLine().trim());

        System.out.print("Second user ID: ");
        Long id2 = Long.parseLong(scanner.nextLine().trim());

        friendshipService.addFriendship(id1, id2);

        System.out.println("Friendship added successfully!");
    }

    private void deleteFriendship()
    {
        System.out.print("First user ID: ");
        Long id1 = Long.parseLong(scanner.nextLine().trim());

        System.out.print("Second user ID: ");
        Long id2 = Long.parseLong(scanner.nextLine().trim());

        friendshipService.deleteFriendship(id1, id2);

        System.out.println("Friendship deleted successfully!");
    }

    private void showNumberOfCommunities()
    {
        int count = communityService.getNumberOfCommunities();

        System.out.println("Number of communities: " + count);
    }

    private void showMostSociableCommunity()
    {
        var community = communityService.getMostSociableCommunity();

        if(community.isEmpty())
        {
            System.out.println("The network is empty!");
            return;
        }

        System.out.println("Most sociable community: " + community);
    }

}
