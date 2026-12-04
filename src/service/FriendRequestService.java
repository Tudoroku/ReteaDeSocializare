package service;

import domain.FriendRequest;
import domain.FriendRequestStatus;
import domain.Friendship;
import domain.FriendshipId;
import repository.FriendRequestRepository;
import repository.FriendshipRepository;
import repository.UserRepository;
import utils.observer.ObservableService;
import utils.observer.SocialChange;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Validates the friend-request workflow and publishes changes after persistence succeeds.
 * Service checks explain invalid actions. Guarded repository writes recheck relevant
 * conditions at the point of mutation to handle concurrent operations.
 */
public final class FriendRequestService extends ObservableService {
    private final UserRepository users;
    private final FriendshipRepository friendships;
    private final FriendRequestRepository requests;

    /**
     * Uses shared repositories so request checks and ordinary social-network reads see the same data.
     * @param users the user repository
     * @param friendships the friendship repository
     * @param requests the workflow repository responsible for atomic approval
     */
    public FriendRequestService(UserRepository users, FriendshipRepository friendships,
                                FriendRequestRepository requests) {
        this.users = users;
        this.friendships = friendships;
        this.requests = requests;
    }

    /**
     * Persists one pending invitation between two existing, distinct users.
     * @param senderId positive ID of the user sending the invitation
     * @param recipientId positive ID of the intended recipient
     * @return the generated request ID
     * @throws IllegalArgumentException if a user is invalid or missing, they are already friends,
     *         or the pair already has a pending request
     */
    public Long sendRequest(Long senderId, Long recipientId) {
        var request = new FriendRequest(null, senderId, recipientId, FriendRequestStatus.PENDING,
                LocalDateTime.now());
        requireUser(senderId, "Sender");
        requireUser(recipientId, "Recipient");
        var pair = new FriendshipId(senderId, recipientId);
        requireNotFriends(pair);
        if (requests.hasPending(pair)) {
            throw new IllegalArgumentException("A pending request already exists between these users.");
        }
        requests.savePending(request);
        notifyObservers(SocialChange.FRIEND_REQUEST_SENT);
        return request.getId();
    }

    /**
     * Reads the current user's full request history.
     * @param recipientId the ID of an existing recipient
     * @return received requests
     */
    public List<FriendRequest> getReceivedRequests(Long recipientId) {
        requireUser(recipientId, "Recipient");
        return requests.findReceived(recipientId);
    }

    /**
     * Accepts a pending request and creates the normalized friendship at the time of acceptance.
     * @param requestId the pending request ID
     * @param actingUserId the ID of the acting recipient
     * @throws IllegalArgumentException if the response is unauthorized, stale or already a friendship
     */
    public void acceptRequest(Long requestId, Long actingUserId) {
        var request = requirePending(requestId, actingUserId);
        var friendship = new Friendship(request.getFromId(), request.getToId());
        if (friendships.findOne(friendship.getId()).isPresent()) {
            // A competing approval can commit between the request and friendship reads.
            requirePending(requestId, actingUserId);
            throw new IllegalArgumentException("These users are already friends.");
        }
        if (!requests.approvePending(requestId, actingUserId, friendship)) {
            throw new IllegalArgumentException("The request is no longer pending or available.");
        }
        notifyObservers(SocialChange.FRIEND_REQUEST_APPROVED);
    }

    /**
     * Persists the recipient's rejection while keeping the record in request history.
     * @param requestId the pending request ID
     * @param actingUserId the ID of the acting recipient
     * @throws IllegalArgumentException if the response is unauthorized or stale
     */
    public void rejectRequest(Long requestId, Long actingUserId) {
        requirePending(requestId, actingUserId);
        if (!requests.rejectPending(requestId, actingUserId)) {
            throw new IllegalArgumentException("The request is no longer pending or available.");
        }
        notifyObservers(SocialChange.FRIEND_REQUEST_REJECTED);
    }

    private FriendRequest requirePending(Long requestId, Long actingUserId) {
        if (requestId == null || requestId <= 0) {
            throw new IllegalArgumentException("Request ID must be positive.");
        }
        requireUser(actingUserId, "Acting user");
        var request = requests.findOne(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Friend request " + requestId + " does not exist."));
        if (!request.getToId().equals(actingUserId)) {
            throw new IllegalArgumentException("Only the recipient can respond to this request.");
        }
        if (request.getStatus() != FriendRequestStatus.PENDING) {
            throw new IllegalArgumentException("This friend request has already been processed.");
        }
        return request;
    }

    private void requireUser(Long id, String role) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException(role + " ID must be positive.");
        }
        if (users.findOne(id).isEmpty()) {
            throw new IllegalArgumentException(role + " with ID " + id + " does not exist.");
        }
    }

    private void requireNotFriends(FriendshipId pair) {
        if (friendships.findOne(pair).isPresent()) {
            throw new IllegalArgumentException("These users are already friends.");
        }
    }
}
