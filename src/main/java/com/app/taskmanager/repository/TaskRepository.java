package com.app.taskmanager.repository;

import com.app.taskmanager.entity.Task;
import com.app.taskmanager.enums.TaskStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TaskRepository extends JpaRepository<Task, Long> {

    @Modifying
    @Query("UPDATE Task t SET t.deletedAt = CURRENT_TIMESTAMP WHERE t.owner.id = :userId AND t.deletedAt IS NULL")
    void softDeleteAllTasksByOwnerId(@Param("userId") Long ownerId);

    Page<Task> findTasksByOwnerId(Long ownerId,
                                  Pageable pageable);

    @Query("SELECT t FROM Task t WHERE " +
            "t.owner.id = :ownerId AND " +
            "(:title IS NULL OR LOWER(t.title) LIKE LOWER(CONCAT('%', :title, '%'))) AND " +
            "(:status IS NULL OR t.taskStatus = :status)")
    Page<Task> findByFilters(@Param("ownerId") Long ownerId,
                             @Param("title") String title,
                             @Param("status") TaskStatus status,
                             Pageable pageable);

    @Modifying
    @Query(nativeQuery = true, value = "DELETE FROM tasks WHERE user_id IN (:ids)")
    void hardDeleteAllByUserIdIn(@Param("ids") List<Long> ids);
}
