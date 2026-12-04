package utils.observer;

/** Identifies the persisted data affected by a single service mutation. */
public enum SocialChange {
    /** A user was created. */
    USER_ADDED,
    /** A user's details were replaced. */
    USER_UPDATED,
    /** A user and their relationships were removed. */
    USER_DELETED,
    /** A friendship was created through the legacy service. */
    FRIENDSHIP_ADDED,
    /** A friendship was removed. */
    FRIENDSHIP_DELETED,
    /** A pending invitation was created. */
    FRIEND_REQUEST_SENT,
    /** An invitation was approved and a friendship was created. */
    FRIEND_REQUEST_APPROVED,
    /** An invitation was rejected. */
    FRIEND_REQUEST_REJECTED
}
