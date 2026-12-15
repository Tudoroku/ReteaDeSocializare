package service;

import repository.RepositoryFactory;
import validation.FriendshipValidator;
import validation.UserValidator;

/**
 * Shared application services and their configured page size.
 *
 * @param users user operations
 * @param friendships paginated friendship operations
 * @param requests friend-request workflow
 * @param reports social network reporting operations
 * @param pageSize configured number of rows per page
 */
public record ServiceFactory(
        UserService users,
        FriendshipService friendships,
        FriendRequestService requests,
        ReportService reports,
        int pageSize
) {
    /**
     * Builds one set of validators, repositories and services
     * from the current configuration.
     *
     * @param repositories the already configured repository factory
     * @return the shared application services
     * @throws IllegalArgumentException if the configuration
     *         does not support the GUI
     * @throws repository.RepositoryException if the request
     *         schema cannot be accessed
     */
    public static ServiceFactory create(RepositoryFactory repositories) {
        int pageSize = repositories.getPageSize()
                .orElseThrow(() -> new IllegalArgumentException(
                        "The GUI requires repository.type=DATABASE."));

        var userValidator = new UserValidator();
        var users = repositories.createUserRepository(userValidator);
        var friendships = repositories.createFriendshipRepository(
                new FriendshipValidator(users));
        var requests = repositories.createFriendRequestRepository();

        return new ServiceFactory(
                new UserService(users, userValidator, friendships),
                new FriendshipService(users, friendships),
                new FriendRequestService(users, friendships, requests),
                new ReportService(users, requests, friendships),
                pageSize
        );
    }
}