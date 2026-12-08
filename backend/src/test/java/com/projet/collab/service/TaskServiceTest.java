package com.projet.collab.service;

import com.projet.collab.dto.request.TaskRequest;
import com.projet.collab.exception.ResourceNotFoundException;
import com.projet.collab.model.Task;
import com.projet.collab.model.User;
import com.projet.collab.repository.TaskRepository;
import com.projet.collab.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TaskServiceTest {

    @Mock private TaskRepository taskRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationService notificationService;
    @Mock private AuditLogService auditLogService;

    @InjectMocks private TaskService taskService;

    private static TaskRequest request(String title, String assigneeId) {
        TaskRequest r = new TaskRequest();
        r.setTitle(title);
        r.setProjectId("p1");
        r.setAssigneeId(assigneeId);
        return r;
    }

    private static User user(String id, String username) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        return u;
    }

    private static Task existingTask(String status, String assigneeId) {
        Task t = new Task();
        t.setId("t1");
        t.setTitle("Maquette");
        t.setProjectId("p1");
        t.setStatus(status);
        t.setAssigneeId(assigneeId);
        return t;
    }

    private void saveReturnsArgumentWithId() {
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> {
            Task t = inv.getArgument(0);
            if (t.getId() == null) t.setId("t1");
            return t;
        });
    }

    @Test
    void create_withAssignee_setsAssigneeNameAndNotifies() {
        saveReturnsArgumentWithId();
        when(userRepository.findById("u1")).thenReturn(Optional.of(user("u1", "alice")));
        TaskRequest request = request("Maquette", "u1");
        request.setPriority("HIGH");
        request.setLabels(List.of("design"));

        Task task = taskService.create(request);

        assertThat(task.getAssigneeName()).isEqualTo("alice");
        assertThat(task.getStatus()).isEqualTo("TODO");
        assertThat(task.getPriority()).isEqualTo("HIGH");
        assertThat(task.getLabels()).containsExactly("design");
        verify(notificationService).notify("u1", "Nouvelle tâche : Maquette", "t1", "p1");
        verify(auditLogService).log("u1", "CREATE", "TASK", "t1");
    }

    @Test
    void create_withoutAssignee_doesNotNotifyAndLogsAsSystem() {
        saveReturnsArgumentWithId();

        Task task = taskService.create(request("Maquette", null));

        assertThat(task.getAssigneeId()).isNull();
        verifyNoInteractions(notificationService);
        verify(auditLogService).log("system", "CREATE", "TASK", "t1");
    }

    @Test
    void update_throwsWhenTaskMissing() {
        when(taskRepository.findById("absent")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> taskService.update("absent", request("x", null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void update_statusChange_notifiesAssigneeAndSystem() {
        saveReturnsArgumentWithId();
        when(taskRepository.findById("t1")).thenReturn(Optional.of(existingTask("TODO", "u1")));
        when(userRepository.findById("u1")).thenReturn(Optional.of(user("u1", "alice")));
        TaskRequest request = request(null, "u1");
        request.setStatus("DONE");

        Task task = taskService.update("t1", request);

        assertThat(task.getStatus()).isEqualTo("DONE");
        verify(notificationService).notify(eq("u1"), contains("passée de TODO à DONE"), eq("t1"), eq("p1"));
        verify(notificationService).notify(eq("system"), anyString(), eq("t1"), eq("p1"));
    }

    @Test
    void update_sameStatus_doesNotNotify() {
        saveReturnsArgumentWithId();
        when(taskRepository.findById("t1")).thenReturn(Optional.of(existingTask("TODO", null)));
        TaskRequest request = request("Nouveau titre", null);
        request.setStatus("TODO");

        Task task = taskService.update("t1", request);

        assertThat(task.getTitle()).isEqualTo("Nouveau titre");
        verifyNoInteractions(notificationService);
    }

    @Test
    void update_withoutAssignee_clearsAssignee() {
        saveReturnsArgumentWithId();
        Task existing = existingTask("TODO", "u1");
        existing.setAssigneeName("alice");
        when(taskRepository.findById("t1")).thenReturn(Optional.of(existing));

        Task task = taskService.update("t1", request(null, null));

        assertThat(task.getAssigneeId()).isNull();
        assertThat(task.getAssigneeName()).isNull();
    }

    @Test
    void addComment_appendsCommentWithAuthorName() {
        saveReturnsArgumentWithId();
        when(taskRepository.findById("t1")).thenReturn(Optional.of(existingTask("TODO", null)));
        when(userRepository.findById("u1")).thenReturn(Optional.of(user("u1", "alice")));

        Task task = taskService.addComment("t1", "u1", "Bien vu");

        assertThat(task.getComments()).hasSize(1);
        assertThat(task.getComments().get(0))
                .containsEntry("text", "Bien vu")
                .containsKey("id");
        assertThat(task.getComments().get(0).get("author").toString()).contains("alice");
    }

    @Test
    void addComment_unknownUser_throws() {
        when(taskRepository.findById("t1")).thenReturn(Optional.of(existingTask("TODO", null)));
        when(userRepository.findById("ghost")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> taskService.addComment("t1", "ghost", "x"))
                .hasMessage("Utilisateur non trouvé");
        verify(taskRepository, never()).save(any());
    }

    @Test
    void delete_delegatesToRepository() {
        taskService.delete("t1");

        verify(taskRepository).deleteById("t1");
    }
}
