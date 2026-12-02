package com.dayquest.socialservice.listener;

import com.dayquest.common.events.UserDeletedEvent;
import com.dayquest.socialservice.repository.CommentRepository;
import com.dayquest.socialservice.repository.FriendshipRepository;
import com.dayquest.socialservice.repository.UserBlockRepository;
import com.dayquest.socialservice.service.GroupService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserDeletedEventListener")
class UserDeletedEventListenerTest {

    @Mock
    private CommentRepository commentRepository;

    @Mock
    private FriendshipRepository friendshipRepository;

    @Mock
    private UserBlockRepository userBlockRepository;

    @Mock
    private GroupService groupService;

    @InjectMocks
    private UserDeletedEventListener listener;

    @Test
    @DisplayName("Deletes comments, friendships and blocks for the deleted user")
    void cleansUpUserData() {
        UUID userId = UUID.randomUUID();
        UserDeletedEvent event = new UserDeletedEvent(userId, "gone");
        when(friendshipRepository.deleteAllForUser(userId)).thenReturn(2);
        when(userBlockRepository.deleteAllForUser(userId)).thenReturn(1);

        listener.handleUserDeletedEvent(event);

        verify(commentRepository).deleteByUserUuid(userId);
        verify(friendshipRepository).deleteAllForUser(userId);
        verify(userBlockRepository).deleteAllForUser(userId);
        verify(groupService).removeUserEverywhere(userId);
    }
}
