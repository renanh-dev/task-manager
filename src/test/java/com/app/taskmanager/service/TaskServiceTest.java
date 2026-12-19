package com.app.taskmanager.service;

import com.app.taskmanager.dto.request.TaskRequest;
import com.app.taskmanager.dto.request.TaskUpdateRequest;
import com.app.taskmanager.dto.response.TaskResponse;
import com.app.taskmanager.entity.Task;
import com.app.taskmanager.entity.User;
import com.app.taskmanager.enums.Role;
import com.app.taskmanager.enums.TaskStatus;
import com.app.taskmanager.exception.ResourceNotFoundException;
import com.app.taskmanager.exception.ForbiddenException;
import com.app.taskmanager.metrics.AppMetrics;
import com.app.taskmanager.repository.TaskRepository;
import com.app.taskmanager.security.AuthUtils;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

@ExtendWith(MockitoExtension.class)
public class TaskServiceTest {

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private AuthUtils authUtils;

    @Mock
    private AppMetrics appMetrics;

    @Mock
    private UserService userService;

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private TaskService taskService;

    private User owner;
    private User otherUser;
    private Task task;

    @BeforeEach
    void setUp() {
        owner = buildUser(1L, "john@email.com", "john");
        otherUser = buildUser(2L, "audrey@email.com", "audrey");

        task = Task.builder()
                .title("Write tests")
                .description("Unit tests")
                .owner(owner)
                .status(TaskStatus.TODO)
                .build();
        setField(task, "id", 10L);
    }

    // - getTask -

    @Test
    void getTask_returnsTask_whenOwnerMatches() {
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task));
        when(authUtils.getCurrentUserId()).thenReturn(owner.getId());

        TaskResponse response = taskService.getTask(10L);

        assertThat(response.id()).isEqualTo(10L);
        assertThat(response.title()).isEqualTo("Write tests");
        assertThat(response.status()).isEqualTo(TaskStatus.TODO);
    }

    @Test
    void getTask_throwResourceNotFound_whenTaskDoesNotExist() {
        when(taskRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> taskService.getTask(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Task not found.");
    }

    @Test
    void getTask_throwsUnauthorized_whenDifferentUserOwnsTask() {
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task)); // task is owned by john
        when(authUtils.getCurrentUserId()).thenReturn(otherUser.getId()); // current user logged in is audrey

        assertThatThrownBy(() -> taskService.getTask(10L))
                .isInstanceOf(ForbiddenException.class);
    }

    // - CreateTask -

    @Test
    void createTask_savesTaskAndReturnsResponse() {
        TaskRequest request = new TaskRequest("something", "nothing");
        when(authUtils.getCurrentUserId()).thenReturn(owner.getId());
        when(entityManager.getReference(User.class, 1L)).thenReturn(owner);

        when(taskRepository.save(any(Task.class))).thenAnswer(invocation -> {
            Task saved = invocation.getArgument(0);
            setField(saved, "id", 20L);
            return saved;
        });

        TaskResponse response = taskService.createTask(request);

        assertThat(response.title()).isEqualTo("something");
        assertThat(response.description()).isEqualTo("nothing");
        assertThat(response.status()).isEqualTo(TaskStatus.TODO);

        verify(taskRepository, times(1)).save(any(Task.class));
    }

    // - deleteTask -

    @Test
    void deleteTask_softDeletesSuccessfully_whenUserMatches() {
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task));
        when(authUtils.getCurrentUserId()).thenReturn(owner.getId());

        taskService.deleteTask(10L);

        verify(taskRepository).save(task);
        assertThat(task.getDeletedAt()).isNotNull();
    }

    @Test
    void deleteTask_throwsUnauthorized_andNeverDeletes_whenWrongUser() {
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task));
        when(authUtils.getCurrentUserId()).thenReturn(otherUser.getId());

        assertThatThrownBy(() -> taskService.deleteTask(10L))
                .isInstanceOf(ForbiddenException.class);
        verify(taskRepository, never()).deleteById(any());
    }

    @Test
    void deleteTask_throwsNotFound_whenTaskDoesNotExist() {
        when(taskRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> taskService.deleteTask(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // - taskUpdate -

    @Test
    void updateTask_changesCompletionStatusSuccessfully() {
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task));
        when(authUtils.getCurrentUserId()).thenReturn(owner.getId());
        when(taskRepository.save(task)).thenReturn(task);

        TaskResponse response = taskService.updateTask(new TaskUpdateRequest("title", "description", TaskStatus.IN_PROGRESS), 10L);

        assertThat(response.title()).isEqualTo("title");
        assertThat(response.description()).isEqualTo("description");
        assertThat(response.status()).isEqualTo(TaskStatus.IN_PROGRESS);
        verify(taskRepository).save(task);
    }

    @Test
    void updateTask_throwsUnauthorized_whenWrongUser() {
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task));
        when(authUtils.getCurrentUserId()).thenReturn(otherUser.getId());

        assertThatThrownBy(() -> taskService.updateTask(new TaskUpdateRequest("title", "description", TaskStatus.IN_PROGRESS), 10L))
                .isInstanceOf(ForbiddenException.class);

        verify(taskRepository, never()).save(any());
    }

    // - Helpers -

    private User buildUser(Long id, String email, String username) {
        User u = User.builder()
                .username(username)
                .email(email)
                .password("password")
                .role(Role.USER)
                .build();

        setField(u, "id", id);
        return u;
    }
}
