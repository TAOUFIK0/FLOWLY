package com.projet.collab.service;

import com.projet.collab.model.Notification;
import com.projet.collab.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock private NotificationRepository notificationRepository;
    @Mock private SimpMessagingTemplate messagingTemplate;

    @InjectMocks private NotificationService notificationService;

    @Test
    void notify_savesUnreadNotificationAndPushesItOverWebSocket() {
        notificationService.notify("u1", "Bonjour", "t1", "p1");

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(saved.capture());
        assertThat(saved.getValue().getUserId()).isEqualTo("u1");
        assertThat(saved.getValue().isRead()).isFalse();
        assertThat(saved.getValue().getTaskId()).isEqualTo("t1");
        verify(messagingTemplate).convertAndSendToUser(eq("u1"), eq("/queue/notifications"), any(Notification.class));
    }

    @Test
    void notify_ignoresWebSocketFailures() {
        doThrow(new MessagingException("hors ligne"))
                .when(messagingTemplate).convertAndSendToUser(anyString(), anyString(), any());

        assertThatCode(() -> notificationService.notify("u1", "Bonjour", null, null)).doesNotThrowAnyException();
        verify(notificationRepository).save(any());
    }

    @Test
    void sendInvitation_storesProjectInviteWithData() {
        notificationService.sendInvitation("u2", "p1", "Site web", "MANAGER", "notif-1");

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(saved.capture());
        Notification n = saved.getValue();
        assertThat(n.getId()).isEqualTo("notif-1");
        assertThat(n.getType()).isEqualTo("PROJECT_INVITE");
        assertThat(n.getMessage()).contains("Site web").contains("MANAGER");
        assertThat(n.getData())
                .containsEntry("projectId", "p1")
                .containsEntry("role", "MANAGER")
                .containsEntry("projectName", "Site web");
    }

    @Test
    void markAllRead_marksEveryNotificationOfUser() {
        Notification a = new Notification();
        Notification b = new Notification();
        when(notificationRepository.findByUserIdOrderByCreatedAtDesc("u1")).thenReturn(List.of(a, b));

        notificationService.markAllRead("u1");

        assertThat(a.isRead()).isTrue();
        assertThat(b.isRead()).isTrue();
        verify(notificationRepository).saveAll(List.of(a, b));
    }

    @Test
    void markAsRead_unknownIdDoesNothing() {
        when(notificationRepository.findById("absent")).thenReturn(Optional.empty());

        notificationService.markAsRead("absent");

        verify(notificationRepository, never()).save(any());
    }

    @Test
    void findById_throwsWhenMissing() {
        when(notificationRepository.findById("absent")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> notificationService.findById("absent"))
                .hasMessage("Notification non trouvée");
    }
}
