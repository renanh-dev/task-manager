package com.app.taskmanager.repository;

import com.app.taskmanager.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsernameOrEmail(String username, String email);

    @Query(nativeQuery = true, value = "SELECT EXISTS (SELECT 1 FROM users WHERE username = :username)")
    boolean existsByUsername(String username);

    @Query(nativeQuery = true, value = "SELECT EXISTS (SELECT 1 FROM users WHERE email = :email)")
    boolean existsByEmail(String email);

    @Query(nativeQuery = true, value = "SELECT EXISTS (SELECT 1 FROM users WHERE username = :username OR email = :email)")
    boolean existsByUsernameOrEmail(String username, String email);

    @Modifying
    @Query("UPDATE User u SET u.deletedAt = CURRENT_TIMESTAMP WHERE u.id = :userId AND u.deletedAt IS NULL")
    void softDeleteByUserId(@Param("userId") Long userId);

    @Transactional
    @Query(nativeQuery = true, value = "SELECT id FROM users WHERE deleted_at IS NOT NULL AND deleted_at < :cutoff LIMIT :batch FOR UPDATE SKIP LOCKED")
    List<Long> findExpiredIds(@Param("cutoff") Instant cutoff, @Param("batch") int batch);

    @Modifying
    @Query(nativeQuery = true, value = "DELETE FROM users WHERE id IN (:ids)")
    int hardDeleteAllByIdIn(@Param("ids") List<Long> ids);
}