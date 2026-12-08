package com.projet.collab.service;

import com.projet.collab.dto.MemberProgressDto;
import com.projet.collab.dto.request.ProjectRequest;
import com.projet.collab.exception.ResourceNotFoundException;
import com.projet.collab.model.Project;
import com.projet.collab.model.Task;
import com.projet.collab.model.User;
import com.projet.collab.repository.ProjectRepository;
import com.projet.collab.repository.TaskRepository;
import com.projet.collab.repository.UserRepository;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProjectServiceTest {

    @Mock private ProjectRepository projectRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private UserRepository userRepository;
    @Mock private TaskRepository taskRepository;

    @InjectMocks private ProjectService projectService;

    private static Project project(String id, String ownerId, String... members) {
        Project p = new Project();
        p.setId(id);
        p.setOwnerId(ownerId);
        p.getMemberIds().add(ownerId);
        p.getMemberRoles().put(ownerId, "OWNER");
        for (String m : members) {
            p.getMemberIds().add(m);
            p.getMemberRoles().put(m, "MEMBER");
        }
        return p;
    }

    private static User user(String id, String username) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setEmail(username + "@example.com");
        return u;
    }

    private static Task task(String assigneeId, String status) {
        Task t = new Task();
        t.setAssigneeId(assigneeId);
        t.setStatus(status);
        return t;
    }

    @Test
    void create_makesCreatorOwnerAndMember() {
        ProjectRequest request = new ProjectRequest();
        request.setName("Site web");
        request.setDescription("Refonte");
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> {
            Project p = inv.getArgument(0);
            p.setId("p1");
            return p;
        });

        Project created = projectService.create(request, "owner");

        assertThat(created.getName()).isEqualTo("Site web");
        assertThat(created.getOwnerId()).isEqualTo("owner");
        assertThat(created.getMemberIds()).containsExactly("owner");
        assertThat(created.getMemberRoles()).containsEntry("owner", "OWNER");
        verify(auditLogService).log("owner", "CREATE", "PROJECT", "p1");
    }

    @Test
    void findById_throwsWhenMissing() {
        when(projectRepository.findById("absent")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> projectService.findById("absent"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void findAll_mergesOwnedAndMemberProjectsWithoutDuplicates() {
        Project p1 = project("p1", "u1");
        Project p2 = project("p2", "other", "u1");
        when(projectRepository.findByOwnerId("u1")).thenReturn(List.of(p1));
        when(projectRepository.findByMemberIdsContaining("u1")).thenReturn(List.of(p1, p2));

        List<Project> result = projectService.findAll("u1");

        assertThat(result).extracting(Project::getId).containsExactly("p1", "p2");
    }

    @Test
    void getMembersWithRoles_fallsBackToOwnerOrMemberWhenRoleMissing() {
        Project p = project("p1", "owner", "m1");
        p.getMemberRoles().clear(); // ancien projet sans memberRoles
        when(projectRepository.findById("p1")).thenReturn(Optional.of(p));
        when(userRepository.findById("owner")).thenReturn(Optional.of(user("owner", "olivia")));
        when(userRepository.findById("m1")).thenReturn(Optional.of(user("m1", "marc")));

        List<Map<String, Object>> members = projectService.getMembersWithRoles("p1", "owner");

        assertThat(members).hasSize(2);
        Map<String, Object> owner = members.stream().filter(m -> m.get("userId").equals("owner")).findFirst().orElseThrow();
        Map<String, Object> member = members.stream().filter(m -> m.get("userId").equals("m1")).findFirst().orElseThrow();
        assertThat(owner).containsEntry("role", "OWNER").containsEntry("isCurrentUser", true);
        assertThat(member).containsEntry("role", "MEMBER").containsEntry("isCurrentUser", false);
    }

    @Nested
    class UpdateMemberRole {

        @Test
        void ownerCanPromoteMemberToManager() {
            Project p = project("p1", "owner", "m1");
            when(projectRepository.findById("p1")).thenReturn(Optional.of(p));

            projectService.updateMemberRole("p1", "owner", "m1", "MANAGER");

            assertThat(p.getMemberRoles()).containsEntry("m1", "MANAGER");
            verify(projectRepository).save(p);
        }

        @Test
        void nonOwnerIsRejected() {
            when(projectRepository.findById("p1")).thenReturn(Optional.of(project("p1", "owner", "m1", "m2")));

            assertThatThrownBy(() -> projectService.updateMemberRole("p1", "m1", "m2", "MANAGER"))
                    .hasMessageContaining("Seul le propriétaire");
            verify(projectRepository, never()).save(any());
        }

        @Test
        void ownerRoleCannotBeChanged() {
            when(projectRepository.findById("p1")).thenReturn(Optional.of(project("p1", "owner")));

            assertThatThrownBy(() -> projectService.updateMemberRole("p1", "owner", "owner", "MEMBER"))
                    .hasMessageContaining("propriétaire");
        }

        @Test
        void targetMustBeMember() {
            when(projectRepository.findById("p1")).thenReturn(Optional.of(project("p1", "owner")));

            assertThatThrownBy(() -> projectService.updateMemberRole("p1", "owner", "stranger", "MANAGER"))
                    .hasMessageContaining("n'est pas membre");
        }

        @Test
        void roleMustBeManagerOrMember() {
            when(projectRepository.findById("p1")).thenReturn(Optional.of(project("p1", "owner", "m1")));

            assertThatThrownBy(() -> projectService.updateMemberRole("p1", "owner", "m1", "OWNER"))
                    .hasMessage("Rôle invalide.");
        }
    }

    @Nested
    class CalculateMemberProgress {

        @Test
        void computesPercentageAndSortsDescending() {
            when(taskRepository.findByProjectId("p1")).thenReturn(List.of(
                    task("u1", "DONE"), task("u1", "TODO"),               // 50 %
                    task("u2", "DONE"), task("u2", "DONE"), task("u2", "DONE"), // 100 %
                    task("u3", "TODO"), task("u3", "IN_PROGRESS"), task("u3", "DONE") // 33,3 %
            ));
            when(userRepository.findById(any())).thenAnswer(inv -> Optional.of(user(inv.getArgument(0), "user-" + inv.getArgument(0))));

            List<MemberProgressDto> progress = projectService.calculateMemberProgress("p1");

            assertThat(progress).extracting(MemberProgressDto::getUserId).containsExactly("u2", "u1", "u3");
            assertThat(progress).extracting(MemberProgressDto::getProgressPercentage).containsExactly(100.0, 50.0, 33.3);
            assertThat(progress.get(1).getTotalTasks()).isEqualTo(2);
            assertThat(progress.get(1).getCompletedTasks()).isEqualTo(1);
        }

        @Test
        void ignoresUnassignedTasksAndLabelsUnknownUsers() {
            when(taskRepository.findByProjectId("p1")).thenReturn(List.of(
                    task(null, "DONE"), task("", "DONE"), task("ghost", "DONE")));
            when(userRepository.findById("ghost")).thenReturn(Optional.empty());

            List<MemberProgressDto> progress = projectService.calculateMemberProgress("p1");

            assertThat(progress).hasSize(1);
            assertThat(progress.get(0).getUsername()).isEqualTo("Utilisateur inconnu");
        }

        @Test
        void returnsEmptyListWhenNoTasks() {
            when(taskRepository.findByProjectId("p1")).thenReturn(Collections.emptyList());

            assertThat(projectService.calculateMemberProgress("p1")).isEmpty();
        }
    }
}
