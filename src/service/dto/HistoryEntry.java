package service.dto;

import domain.FriendRequestStatus;
import domain.User;

import java.time.LocalDateTime;

public record HistoryEntry(LocalDateTime date, HistoryEntryType type, User user, FriendRequestStatus status) {
}