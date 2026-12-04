package service;

import domain.Friendship;
import domain.FriendshipId;
import domain.User;
import repository.FriendshipPagingRepository;
import repository.FriendshipRepository;
import repository.UserRepository;
import util.paging.Page;
import util.paging.Pageable;
import utils.observer.ObservableService;
import utils.observer.SocialChange;

import java.util.List;

/**
 * Constructs normalized friendships, checks participating users on insertion,
 * and delegates storage and deletion to the friendship repository.
 */
public class FriendshipService extends ObservableService {
    private final UserRepository userRepo;
    private final FriendshipRepository friendshipRepo;

    /**
     * Stores dependencies without checking them for null.
     * @param userRepo the repository queried for participating users
     * @param friendshipRepo the repository used for friendship mutations
     */
    public FriendshipService(UserRepository userRepo, FriendshipRepository friendshipRepo) {
        this.userRepo = userRepo;
        this.friendshipRepo = friendshipRepo;
    }

    /**
     * Reports which friendship creation workflow the current storage mode supports.
     * @return true when the legacy console can create friendships directly
     */
    public boolean allowsDirectCreation() {
        return friendshipRepo.allowsDirectCreation();
    }

    /**
     * Constructs a friendship dated now, checks both users, then delegates insertion.
     * The service itself does not invoke a validator; a FILE repository validates
     * again before storing. Reversed IDs identify the same friendship.
     * @param id1 one non-null, positive user ID, distinct from id2
     * @param id2 the other non-null, positive user ID
     * @throws IllegalArgumentException if IDs are invalid, a user is absent, or
     *         the repository already contains the friendship
     * @throws validation.ValidationException if the repository's validator rejects the friendship
     * @throws repository.RepositoryException if repository persistence fails
     * @throws UnsupportedOperationException if friendships must be created through invitations
     *         or a delegated operation is not implemented
     * @throws NullPointerException if a required repository dependency is null
     */
    public void addFriendship(Long id1, Long id2)
    {
        if (!allowsDirectCreation()) {
            throw new UnsupportedOperationException("Use the JavaFX friend-request workflow to create database friendships.");
        }
        Friendship friendship = new Friendship(id1, id2);
        if (userRepo.findOne(id1).isEmpty() || userRepo.findOne(id2).isEmpty())
        {
            throw new IllegalArgumentException("Users not found");
        }
        friendshipRepo.save(friendship);
        notifyObservers(SocialChange.FRIENDSHIP_ADDED);
    }

    /**
     * Delegates deletion using a normalized pair, without checking user existence.
     * @param id1 one non-null, positive user ID, distinct from id2
     * @param id2 the other non-null, positive user ID
     * @throws IllegalArgumentException if IDs are invalid or the friendship is absent
     * @throws repository.RepositoryException if repository persistence fails
     * @throws UnsupportedOperationException if deletion is not implemented
     * @throws NullPointerException if the friendship repository dependency is null
     */
    public void deleteFriendship(Long id1, Long id2)
    {
        friendshipRepo.delete(new FriendshipId(id1, id2))
                .orElseThrow(() -> new IllegalArgumentException("Invalid ID"));
        notifyObservers(SocialChange.FRIENDSHIP_DELETED);
    }

    /**
     * Returns all friendships involving the specified user.
     *
     * @param userId the identifier to match against either end of a friendship
     * @return a list of matching friendships, or an empty list if none match
     * @throws UnsupportedOperationException if the repository cannot list friendships
     */
    public List<Friendship> getFriendshipsOf(Long userId) {
        return friendshipRepo.findAll(friendship ->
                friendship.getId().firstId().equals(userId)
                        || friendship.getId().secondId().equals(userId));
    }

    /**
     * Reports whether the configured repository supports friend pagination.
     *
     * @return true if paginated friend queries are available
     */
    public boolean supportsFriendPagination() {
        return friendshipRepo instanceof FriendshipPagingRepository;
    }

    /**
     * Validates the selected user and retrieves one page of their friends.
     *
     * @param userId the positive ID of an existing user
     * @param pageable the non-null page request
     * @return the friends on the requested page and the total friend count
     * @throws IllegalArgumentException if the ID is null, non-positive or absent, or the request is null
     * @throws UnsupportedOperationException if the repository does not support pagination
     * @throws repository.RepositoryException if persistence access fails
     */
    public Page<User> getFriendsOnPage(Long userId, Pageable pageable) {
        if (!(friendshipRepo instanceof FriendshipPagingRepository pagingRepository)) {
            throw new UnsupportedOperationException("Friend pagination is unavailable in this storage mode.");
        }
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("User ID must be positive.");
        }
        if (pageable == null) {
            throw new IllegalArgumentException("Page request cannot be null.");
        }
        if (userRepo.findOne(userId).isEmpty()) {
            throw new IllegalArgumentException("User with ID " + userId + " does not exist.");
        }
        return pagingRepository.findFriendsOnPage(userId, pageable);
    }
}
