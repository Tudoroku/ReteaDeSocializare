package repository;

import domain.User;

/** Repository specialization for users identified by {@link Long} values. */
public interface UserRepository extends Repository<Long, User>{
    default boolean generatesIds() {
        return false;
    }

    /**
     * Replaces the names only if the stored row still matches the supplied snapshot.
     * @param original the user as read when editing started
     * @param replacement the new names and the same user ID
     * @return true on update, false if the user was deleted or the names changed
     * @throws UnsupportedOperationException if the storage mode does not support optimistic editing
     */
    default boolean updateIfUnchanged(User original, User replacement) {
        throw new UnsupportedOperationException("Optimistic editing requires database storage.");
    }

    /**
     * Indicates whether deleting a user also removes their friendships in the same operation.
     * @return true for storage with cascading friendship deletion
     */
    default boolean cascadesFriendshipDeletion() {
        return false;
    }
}
