package com.app.taskmanager.service;

import com.app.taskmanager.repository.RefreshTokenRepository;
import com.app.taskmanager.repository.TaskRepository;
import com.app.taskmanager.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
@RequiredArgsConstructor
public class HardDeletionService {

    private final TaskRepository taskRepository;

    private final UserRepository userRepository;

    private final RefreshTokenRepository refreshTokenRepository;

    private final TransactionTemplate template;

    @Value("${hard.delete.batch-size:500}")
    private int BATCH; // amount of users to hard delete one transaction at a time

    @Value("${soft.deleted.users.retention-days:30}")
    private int DAYS;

    @Scheduled(cron = "0 0 3 * * *")
    public void run() {
        Instant cutoff = Instant.now().minus(Duration.ofDays(DAYS));
        int total = 0, n;
        do {
            n = Objects.requireNonNull(template.execute(status -> hardDeleteUserBatch(cutoff)));
            total += n;
        } while (n > 0 && n == BATCH);
        log.info("Hard deleted {} users", total);
    }

    public int hardDeleteUserBatch(Instant cutoff) {
        List<Long> ids = userRepository.findExpiredIds(cutoff, BATCH);
        if (ids.isEmpty()) return 0;

        refreshTokenRepository.hardDeleteAllByUserIdIn(ids);
        taskRepository.hardDeleteAllByUserIdIn(ids);
        return userRepository.hardDeleteAllByIdIn(ids);
    }
}
