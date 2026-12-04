package repository;

import domain.Friendship;
import domain.FriendshipId;

/** Repository specialization for friendships identified by normalized user pairs. */
public interface FriendshipRepository extends Repository<FriendshipId, Friendship>{
    /**
     * Indicates whether this storage mode supports the legacy direct creation workflow.
     * @return true when the service may create a friendship without an invitation
     */
    default boolean allowsDirectCreation() {
        return true;
    }
}
