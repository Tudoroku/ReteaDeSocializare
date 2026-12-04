package repository;

import domain.User;

/** Repository specialization for users identified by {@link Long} values. */
public interface UserRepository extends Repository<Long, User>{
    default boolean generatesIds() {
        return false;
    }

    /**
     * Indicates whether deleting a user also removes their friendships in the same operation.
     * @return true for storage with cascading friendship deletion
     */
    default boolean cascadesFriendshipDeletion() {
        return false;
    }
}
