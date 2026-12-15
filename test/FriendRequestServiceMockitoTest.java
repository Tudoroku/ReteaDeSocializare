import domain.FriendRequest;
import domain.FriendRequestStatus;
import domain.Friendship;
import domain.FriendshipId;
import domain.User;
import repository.FriendRequestRepository;
import repository.FriendshipRepository;
import repository.UserRepository;
import service.FriendRequestService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Unit tests for the friend-request workflow using mocked repositories. */
@ExtendWith(MockitoExtension.class)
class FriendRequestServiceMockitoTest {

    @Mock
    private UserRepository users;

    @Mock
    private FriendshipRepository friendships;

    @Mock
    private FriendRequestRepository requests;

    private FriendRequestService service;

    @BeforeEach
    void setUp() {
        service = new FriendRequestService(
                users, friendships, requests
        );
    }

    /** Rejects invitations sent to the same user. */
    @Test
    void rejectsSelfRequest() {
        assertThrows(IllegalArgumentException.class,
                () -> service.sendRequest(1L, 1L));

        verify(requests, never()).savePending(any());
    }

    /** Rejects a duplicate pending invitation. */
    @Test
    void rejectsDuplicatePendingRequest() {
        FriendshipId pair = new FriendshipId(1L, 2L);

        when(users.findOne(1L))
                .thenReturn(Optional.of(mock(User.class)));

        when(users.findOne(2L))
                .thenReturn(Optional.of(mock(User.class)));

        when(friendships.findOne(pair))
                .thenReturn(Optional.empty());

        when(requests.hasPending(pair))
                .thenReturn(true);

        assertThrows(IllegalArgumentException.class,
                () -> service.sendRequest(1L, 2L));

        verify(requests).hasPending(pair);
        verify(requests, never()).savePending(any());
    }

    /** Delegates approval and friendship creation atomically. */
    @Test
    void acceptsPendingRequest() {
        FriendRequest request = new FriendRequest(
                10L, 1L, 2L,
                FriendRequestStatus.PENDING,
                LocalDateTime.now()
        );

        FriendshipId pair = new FriendshipId(1L, 2L);

        when(users.findOne(2L))
                .thenReturn(Optional.of(mock(User.class)));

        when(requests.findOne(10L))
                .thenReturn(Optional.of(request));

        when(friendships.findOne(pair))
                .thenReturn(Optional.empty());

        when(requests.approvePending(
                eq(10L), eq(2L), any(Friendship.class)))
                .thenReturn(true);

        assertDoesNotThrow(
                () -> service.acceptRequest(10L, 2L));

        ArgumentCaptor<Friendship> captor =
                ArgumentCaptor.forClass(Friendship.class);

        verify(requests).approvePending(
                eq(10L), eq(2L), captor.capture());

        assertEquals(pair, captor.getValue().getId());

        verify(requests, never())
                .rejectPending(anyLong(), anyLong());
    }

    /** Rejects an invitation without creating a friendship. */
    @Test
    void rejectsPendingRequest() {
        FriendRequest request = new FriendRequest(
                10L, 1L, 2L,
                FriendRequestStatus.PENDING,
                LocalDateTime.now()
        );

        when(users.findOne(2L))
                .thenReturn(Optional.of(mock(User.class)));

        when(requests.findOne(10L))
                .thenReturn(Optional.of(request));

        when(requests.rejectPending(10L, 2L))
                .thenReturn(true);

        assertDoesNotThrow(
                () -> service.rejectRequest(10L, 2L));

        verify(requests).rejectPending(10L, 2L);

        verify(requests, never()).approvePending(
                anyLong(), anyLong(), any(Friendship.class));

        verifyNoInteractions(friendships);
    }
}