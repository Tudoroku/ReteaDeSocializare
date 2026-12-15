package service;

import domain.FriendRequestStatus;
import repository.FriendRequestRepository;
import repository.FriendshipRepository;
import repository.UserRepository;
import service.dto.*;
import domain.FriendRequest;
import javax.swing.*;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import domain.User;

public class ReportService {
    private final UserRepository userRepo;
    private final FriendRequestRepository requestRepo;
    private final FriendshipRepository friendshipRepo;

    public ReportService(UserRepository userRepo, FriendRequestRepository requestRepo, FriendshipRepository friendshipRepo) {
        this.userRepo = userRepo;
        this.requestRepo = requestRepo;
        this.friendshipRepo = friendshipRepo;
    }
    public List<HistoryEntry> getHistory(Long userId, LocalDate from, LocalDate to)
    {
        if (from == null || to == null) {
            throw new IllegalArgumentException("Datele 'from' și 'to' sunt obligatorii.");
        }
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("Data de început ('from') nu poate fi după data de sfârșit ('to').");
        }
        if (Objects.isNull(userId) || userId == 0L)
        {
            throw new IllegalArgumentException("User ID cannot be null or 0!");
        }

        var userFriendships = friendshipRepo.findAll(friendship ->
                friendship.getId().firstId().equals(userId) ||
                        friendship.getId().secondId().equals(userId));

        var friendRequests = requestRepo.findAll(friendRequest ->
                friendRequest.getToId().equals(userId) ||
                friendRequest.getFromId().equals(userId));

        Stream<HistoryEntry> friendshipHistory =
                StreamSupport.stream(userFriendships.spliterator(), false)
                        .map(friendship ->
                        {
                            Long otherId =
                                    friendship.getId().firstId().equals(userId) ?
                                            friendship.getId().secondId() : friendship.getId().firstId();
                            User otherUser = userRepo.findOne(otherId).orElseThrow();
                            return new HistoryEntry(
                                    friendship.getCreatedAt(),
                                    HistoryEntryType.FRIENDSHIP_CREATED,
                                    otherUser,
                                    null
                            );
                        });
        Stream<HistoryEntry> requestHistory =
                StreamSupport.stream(friendRequests.spliterator(), false)
                        .map(request -> {
                            boolean sent = request.getFromId().equals(userId);

                            Long otherId = sent
                                    ? request.getToId()
                                    : request.getFromId();

                            User otherUser = userRepo.findOne(otherId)
                                    .orElseThrow();

                            return new HistoryEntry(
                                    request.getDate(),
                                    sent ? HistoryEntryType.REQUEST_SENT
                                            : HistoryEntryType.REQUEST_RECEIVED,
                                    otherUser,
                                    request.getStatus()
                            );
                        });

        return Stream.concat(friendshipHistory, requestHistory)
                .filter(entry -> {
                    LocalDate date = entry.date().toLocalDate();
                    return !date.isBefore(from) && !date.isAfter(to);
                })
                .sorted(Comparator.comparing(HistoryEntry::date))
                .collect(Collectors.toList());
    }


    public List<UserStat> getTopUsers(int n) {
        if (n <= 0) {
            throw new IllegalArgumentException("N must be positive.");
        }

        Map<Long, Long> friendCounts =
                StreamSupport.stream(friendshipRepo.findAll().spliterator(), false)
                        .flatMap(friendship -> Stream.of(
                                friendship.getId().firstId(),
                                friendship.getId().secondId()
                        ))
                        .collect(Collectors.groupingBy(
                                id -> id,
                                Collectors.counting()
                        ));

        return StreamSupport.stream(userRepo.findAll().spliterator(), false)
                .map(user -> new UserStat(
                        user,
                        friendCounts.getOrDefault(user.getId(), 0L)
                ))
                .sorted(Comparator.comparingLong(UserStat::friendCount)
                        .reversed()
                        .thenComparing(stat -> stat.user().getLastName())
                        .thenComparing(stat -> stat.user().getFirstName()))
                .limit(n)
                .collect(Collectors.toList());
    }

    public List<FriendSuggestion> getFriendSuggestions(Long userId) {
        if (userId == null || userId <= 0L) {
            throw new IllegalArgumentException("Invalid user ID.");
        }

        Map<Long, Set<Long>> adjacency =
                StreamSupport.stream(friendshipRepo.findAll().spliterator(), false)
                        .flatMap(friendship -> Stream.of(
                                Map.entry(
                                        friendship.getId().firstId(),
                                        friendship.getId().secondId()
                                ),
                                Map.entry(
                                        friendship.getId().secondId(),
                                        friendship.getId().firstId()
                                )
                        ))
                        .collect(Collectors.groupingBy(
                                Map.Entry::getKey,
                                Collectors.mapping(
                                        Map.Entry::getValue,
                                        Collectors.toSet()
                                )
                        ));

        Set<Long> directFriends =
                adjacency.getOrDefault(userId, Set.of());

        Map<Long, Long> mutualCounts = directFriends.stream()
                .flatMap(friendId ->
                        adjacency.getOrDefault(friendId, Set.of()).stream())
                .filter(candidateId -> !candidateId.equals(userId))
                .filter(candidateId -> !directFriends.contains(candidateId))
                .collect(Collectors.groupingBy(
                        id -> id,
                        Collectors.counting()
                ));

        return StreamSupport.stream(userRepo.findAll().spliterator(), false)
                .filter(user -> mutualCounts.containsKey(user.getId()))
                .map(user -> new FriendSuggestion(
                        user,
                        mutualCounts.get(user.getId())
                ))
                .sorted(Comparator.comparingLong(FriendSuggestion::mutualFriendCount)
                        .reversed()
                        .thenComparing(suggestion -> suggestion.user().getLastName())
                        .thenComparing(suggestion -> suggestion.user().getFirstName()))
                .collect(Collectors.toList());
    }

    public List<RequestStat> getRequestStats() {
        Map<FriendRequestStatus, Long> counts =
                StreamSupport.stream(requestRepo.findAll().spliterator(), false)
                        .collect(Collectors.groupingBy(
                                FriendRequest::getStatus,
                                Collectors.counting()
                        ));

        return Arrays.stream(FriendRequestStatus.values())
                .map(status -> new RequestStat(
                        status,
                        counts.getOrDefault(status, 0L)
                ))
                .collect(Collectors.toList());
    }

    public List<MonthlyFriendshipStat> getMonthlyFriendshipStats() {
        Map<YearMonth, Long> counts =
                StreamSupport.stream(friendshipRepo.findAll().spliterator(), false)
                        .collect(Collectors.groupingBy(
                                friendship -> YearMonth.from(
                                        friendship.getCreatedAt()
                                ),
                                Collectors.counting()
                        ));

        return counts.entrySet().stream()
                .map(entry -> new MonthlyFriendshipStat(
                        entry.getKey(),
                        entry.getValue()
                ))
                .sorted(Comparator.comparing(MonthlyFriendshipStat::month))
                .collect(Collectors.toList());
    }

}
