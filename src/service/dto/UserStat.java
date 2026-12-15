package service.dto;

import domain.User;

public record UserStat(User user, long friendCount) {
}
