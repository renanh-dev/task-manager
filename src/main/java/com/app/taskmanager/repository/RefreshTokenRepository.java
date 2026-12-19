package com.app.taskmanager.repository;

import com.app.taskmanager.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    @Query("SELECT rt FROM RefreshToken rt JOIN FETCH rt.owner WHERE rt.tokenHash = :tokenHash")
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("UPDATE RefreshToken t SET t.revoked = true WHERE t.owner.id = :userId AND t.revoked = false")
    void revokeAllByUserId(@Param("userId") Long userId);

    @Modifying
    @Query(nativeQuery = true, value = "DELETE FROM refresh_tokens WHERE user_id IN (:ids)")
    void hardDeleteAllByUserIdIn(@Param("ids") List<Long> ids);
}
