package com.projet.collab.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.projet.collab.model.Notification;
import com.projet.collab.model.Project;
import com.projet.collab.repository.NotificationRepository;
import com.projet.collab.repository.ProjectRepository;
import com.projet.collab.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Parcours complet : création de projet, invitation, acceptation, gestion des rôles. */
class ProjectInvitationIT extends AbstractIntegrationTest {

    @Autowired private ProjectRepository projectRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private NotificationRepository notificationRepository;

    private String ownerToken;
    private String guestToken;
    private String guestId;
    private String projectId;

    @BeforeEach
    void setUpProject() throws Exception {
        ownerToken = register("owner").get("token").asText();
        JsonNode guest = register("guest");
        guestToken = guest.get("token").asText();
        guestId = guest.get("user").get("id").asText();
        projectId = createProject(ownerToken, "Site web");
    }

    private void invite(String token, String email, String role, int expectedStatus) throws Exception {
        mockMvc.perform(post("/api/projects/{id}/invitations", projectId)
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "role", role))))
                .andExpect(status().is(expectedStatus));
    }

    private void acceptInvitation() throws Exception {
        String notifId = notificationRepository.findByUserIdOrderByCreatedAtDesc(guestId).get(0).getId();
        mockMvc.perform(post("/api/projects/invitations/{id}/respond", notifId)
                        .header("Authorization", bearer(guestToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("accepted", true))))
                .andExpect(status().isOk());
    }

    @Test
    void createdProject_hasCreatorAsOwner() throws Exception {
        mockMvc.perform(get("/api/projects/{id}/members", projectId)
                        .header("Authorization", bearer(ownerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].role").value("OWNER"))
                .andExpect(jsonPath("$[0].isCurrentUser").value(true));

        mockMvc.perform(get("/api/projects").header("Authorization", bearer(ownerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Site web"));
    }

    @Test
    void owner_canInvite_andInviteeReceivesNotification() throws Exception {
        invite(ownerToken, "guest@example.com", "MEMBER", 200);

        List<Notification> notifications = notificationRepository.findByUserIdOrderByCreatedAtDesc(guestId);
        assertThat(notifications).hasSize(1);
        assertThat(notifications.get(0).getType()).isEqualTo("PROJECT_INVITE");
        assertThat(notifications.get(0).getData()).containsEntry("projectId", projectId);
    }

    @Test
    void nonMember_cannotInvite() throws Exception {
        register("third");

        invite(guestToken, "third@example.com", "MEMBER", 403);
    }

    @Test
    void invitingUnknownEmail_isRejected() throws Exception {
        invite(ownerToken, "inconnu@example.com", "MEMBER", 400);
    }

    @Test
    void acceptingInvitation_addsMemberWithRole_andDeletesNotification() throws Exception {
        invite(ownerToken, "guest@example.com", "MANAGER", 200);

        acceptInvitation();

        Project project = projectRepository.findById(projectId).orElseThrow();
        assertThat(project.getMemberIds()).contains(guestId);
        assertThat(project.getMemberRoles()).containsEntry(guestId, "MANAGER");
        assertThat(userRepository.findById(guestId).orElseThrow().getProjectIds()).contains(projectId);
        assertThat(notificationRepository.findByUserIdOrderByCreatedAtDesc(guestId)).isEmpty();

        mockMvc.perform(get("/api/projects").header("Authorization", bearer(guestToken)))
                .andExpect(jsonPath("$[0].id").value(projectId));
    }

    @Test
    void manager_canInvite_butExistingMemberIsRejected() throws Exception {
        invite(ownerToken, "guest@example.com", "MANAGER", 200);
        acceptInvitation();
        register("third");

        invite(guestToken, "third@example.com", "MEMBER", 200);
        invite(guestToken, "owner@example.com", "MEMBER", 409);
    }

    @Test
    void onlyOwner_canChangeRoles() throws Exception {
        invite(ownerToken, "guest@example.com", "MEMBER", 200);
        acceptInvitation();
        String ownerId = projectRepository.findById(projectId).orElseThrow().getOwnerId();

        mockMvc.perform(patch("/api/projects/{p}/members/{u}/role", projectId, guestId)
                        .header("Authorization", bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("role", "MANAGER"))))
                .andExpect(status().isOk());
        assertThat(projectRepository.findById(projectId).orElseThrow().getMemberRoles())
                .containsEntry(guestId, "MANAGER");

        mockMvc.perform(patch("/api/projects/{p}/members/{u}/role", projectId, ownerId)
                        .header("Authorization", bearer(guestToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("role", "MEMBER"))))
                .andExpect(status().isForbidden());
    }
}
