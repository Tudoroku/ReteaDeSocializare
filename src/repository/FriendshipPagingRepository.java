package repository;

import domain.User;
import util.paging.Page;
import util.paging.Pageable;

/** Adds paginated retrieval of a user's friends to the friendship repository contract. */
public interface FriendshipPagingRepository extends FriendshipRepository {
    /**
     * Fetches one page of friends ordered by user ID and counts all friendships of the given user.
     *
     * @param userId the positive ID whose friendships to match
     * @param pageable the non-null page request
     * @return the requested page and total count, with an empty list when no rows match the page
     * @throws IllegalArgumentException if the user ID is null or non-positive, or the request is null
     * @throws RepositoryException if persistence access fails
     */
    Page<User> findFriendsOnPage(Long userId, Pageable pageable);
}
