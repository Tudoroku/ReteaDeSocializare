package service;

import domain.Friendship;
import domain.User;
import repository.FriendshipRepository;
import repository.UserPagingRepository;
import repository.UserRepository;
import util.paging.Page;
import util.paging.Pageable;
import validation.Validator;
import repository.RepositoryException;

import java.util.Objects;


/**
 * Validates user insertion and coordinates user deletion with friendship cleanup.
 * Repositories perform their own persistence. Multi-repository operations are
 * sequential and have no service-level rollback.
 */
public class UserService {
    private final UserRepository userRepo;
    private final Validator<User> validator;
    private final FriendshipRepository friendshipRepo;

    /**
     * Binds the repositories and insertion validator.
     * @param userRepo the non-null user repository
     * @param validator the non-null validator called before inserting users
     * @param friendshipRepo the non-null repository used for friendship cleanup
     * @throws NullPointerException if any dependency is null
     */
    public UserService(UserRepository userRepo, Validator<User> validator, FriendshipRepository friendshipRepo) {
        this.userRepo = Objects.requireNonNull(userRepo);
        this.validator = Objects.requireNonNull(validator);
        this.friendshipRepo = Objects.requireNonNull(friendshipRepo);
    }

    /**
     * Validates the supplied user, then delegates insertion to the user repository.
     * A FILE repository may validate the user again. Validation failure prevents
     * the insertion call; persistence and duplicate handling belong to the repository.
     * @param user the user accepted by the configured validator and repository
     * @throws validation.ValidationException if validation rejects the user
     * @throws IllegalArgumentException if repository argument or duplicate checks fail
     * @throws repository.RepositoryException if repository persistence fails
     * @throws UnsupportedOperationException if insertion is not implemented
     */
    public Long addUser(User user) {
        validator.validate(user);
        userRepo.save(user);
        return user.getId();
    }
    public boolean generatesUserIds() {
        return userRepo.generatesIds();
    }

    /**
     * Reports whether the configured repository supports user pagination.
     *
     * @return true if paginated user queries are available
     */
    public boolean supportsUserPagination() {
        return userRepo instanceof UserPagingRepository;
    }

    /**
     * Retrieves a page of users from the configured repository.
     *
     * @param pageable the non-null page request
     * @return the users on the requested page and the total user count
     * @throws IllegalArgumentException if the page request is null
     * @throws UnsupportedOperationException if the repository does not support pagination
     * @throws RepositoryException if persistence access fails
     */
    public Page<User> getUsersOnPage(Pageable pageable) {
        if (!(userRepo instanceof UserPagingRepository pagingRepository)) {
            throw new UnsupportedOperationException("User pagination is unavailable in this storage mode.");
        }
        if (pageable == null) {
            throw new IllegalArgumentException("Page request cannot be null.");
        }
        return pagingRepository.findAllOnPage(pageable);
    }

    /**
     * Deletes a user after deleting all friendships involving that user.
     * If a deletion fails, any friendships already deleted are not restored.
     *
     * @param id the identifier of the user to delete
     * @throws IllegalArgumentException if the user does not exist
     * @throws RepositoryException if a deletion cannot be persisted
     * @throws UnsupportedOperationException if a repository operation is unsupported
     */
    public void deleteUser(Long id) {
        if (userRepo.findOne(id).isEmpty()) {
            throw new IllegalArgumentException("User with ID: " + id + " doesn't exist");
        }

        friendshipRepo.findAll(friendship ->
                        friendship.getId().firstId().equals(id)
                                || friendship.getId().secondId().equals(id))
                .stream()
                .map(Friendship::getId)
                .forEach(friendshipRepo::delete);

        userRepo.delete(id);
    }
}
