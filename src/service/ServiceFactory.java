package service;

import repository.RepositoryFactory;
import validation.FriendshipValidator;
import validation.UserValidator;

/**
 * Shared Lab 7 services and their configured page size.
 * @param users user operations
 * @param friendships paginated friendship operations
 * @param requests friend-request workflow
 * @param pageSize configured number of rows per page
 */
public record ServiceFactory(UserService users, FriendshipService friendships,
                             FriendRequestService requests, int pageSize) {
    /**
     * Builds one set of validators, repositories and services from the current configuration.
     * @param repositories the already configured repository factory
     * @return the shared services used by the main window and its dialogs
     * @throws IllegalArgumentException if the configuration does not support the Lab 7 GUI
     * @throws repository.RepositoryException if the request schema cannot be accessed
     */
    public static ServiceFactory create(RepositoryFactory repositories) {
        int pageSize = repositories.getPageSize()
                .orElseThrow(() -> new IllegalArgumentException("The Lab 7 GUI requires repository.type=DATABASE."));
        var userValidator = new UserValidator();
        var users = repositories.createUserRepository(userValidator);
        var friendships = repositories.createFriendshipRepository(new FriendshipValidator(users));
        var requests = repositories.createFriendRequestRepository();
        return new ServiceFactory(new UserService(users, userValidator, friendships),
                new FriendshipService(users, friendships), new FriendRequestService(users, friendships, requests),
                pageSize);
    }
}
