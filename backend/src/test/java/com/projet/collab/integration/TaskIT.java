package com.projet.collab.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.projet.collab.repository.NotificationRepository;
import com.projet.collab.repository.TaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cycle de vie d'une tâche : création, liste, changement de statut, commentaire, suppression. */
class TaskIT extends AbstractIntegrationTest {

    @Autowired private TaskRepository taskRepository;
    @Autowired private NotificationRepository notificationRepository;

    private String token;
    private String userId;
    private String projectId;

    @BeforeEach
    void setUpProject() throws Exception {
        JsonNode alice = register("alice");
        token = alice.get("token").asText();
        userId = alice.get("user").get("id").asText();
        projectId = createProject(token, "Site web");
    }

    private String createTask(String title) throws Exception {
        return read(mockMvc.perform(post("/api/tasks")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", title, "projectId", projectId, "assigneeId", userId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TODO"))
                .andExpect(jsonPath("$.assigneeName").value("alice"))
                .andReturn()).get("id").asText();
    }

    @Test
    void createdTask_isListedInProject_andAssigneeIsNotified() throws Exception {
        createTask("Maquette");

        mockMvc.perform(get("/api/projects/{id}/tasks", projectId).header("Authorization", bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].title").value("Maquette"));
        assertThat(notificationRepository.findByUserIdOrderByCreatedAtDesc(userId)).hasSize(1);
    }

    @Test
    void createTask_requiresTitleAndProject() throws Exception {
        mockMvc.perform(post("/api/tasks")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("description", "sans titre"))))
                .andExpect(status().isBadRequest());
        assertThat(taskRepository.count()).isZero();
    }

    @Test
    void updatingStatus_persistsAndUpdatesDashboardStats() throws Exception {
        String taskId = createTask("Maquette");
        createTask("Intégration");

        mockMvc.perform(patch("/api/tasks/{id}", taskId)
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "DONE", "assigneeId", userId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"));

        mockMvc.perform(get("/api/projects/{id}/dashboard-stats", projectId).header("Authorization", bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(userId))
                .andExpect(jsonPath("$[0].totalTasks").value(2))
                .andExpect(jsonPath("$[0].completedTasks").value(1))
                .andExpect(jsonPath("$[0].progressPercentage").value(50.0));
    }

    @Test
    void updatingUnknownTask_returns404() throws Exception {
        mockMvc.perform(patch("/api/tasks/{id}", "inexistante")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "DONE"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void comment_isAddedWithAuthenticatedUserAsAuthor() throws Exception {
        String taskId = createTask("Maquette");

        mockMvc.perform(post("/api/tasks/{id}/comments", taskId)
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("text", "Bien vu"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comments", hasSize(1)))
                .andExpect(jsonPath("$.comments[0].text").value("Bien vu"))
                .andExpect(jsonPath("$.comments[0].author.name").value("alice"));
    }

    @Test
    void deletedTask_disappearsFromProject() throws Exception {
        String taskId = createTask("Maquette");

        mockMvc.perform(delete("/api/tasks/{id}", taskId).header("Authorization", bearer(token)))
                .andExpect(status().isOk());

        assertThat(taskRepository.findById(taskId)).isEmpty();
    }
}
