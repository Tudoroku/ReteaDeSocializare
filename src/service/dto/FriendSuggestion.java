package service.dto;

import domain.User;


public record FriendSuggestion(User user, long mutualFriendCount) {
}
