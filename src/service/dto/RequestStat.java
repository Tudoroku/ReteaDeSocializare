package service.dto;

import domain.FriendRequestStatus;

public record RequestStat(FriendRequestStatus status, long count) {
}
