package com.towinly.messaging;

import com.towinly.block.entity.UserBlock;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.MessageChannel;
import com.towinly.connection.entity.Connection;
import com.towinly.messaging.entity.Message;
import com.towinly.messaging.repository.MessageRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class UnreadConversationsDbTest {
    @Autowired TestEntityManager em;
    @Autowired MessageRepository messages;

    @Test
    void onePerPrivateConversationExcludingBothDirectionsOfBlocking() {
        User viewer = user(), first = user(), second = user(), third = user();
        Connection a = connect(viewer, first);
        Connection b = connect(second, viewer);
        Connection c = connect(viewer, third);
        note(a, first);
        note(a, first);
        note(b, second);
        note(c, viewer);
        note(c, third).setSeenAt(LocalDateTime.now());
        note(c, third).setChannel(MessageChannel.FAMILY_UPDATES);
        note(connect(second, third), third);
        assertThat(unread(viewer)).isEqualTo(2);
        em.persist(UserBlock.builder().blocker(viewer).blocked(first).build());
        assertThat(unread(viewer)).isEqualTo(1);
        em.persist(UserBlock.builder().blocker(second).blocked(viewer).build());
        assertThat(unread(viewer)).isZero();
    }

    @Test
    void aChatThatCanNoLongerBeOpenedIsNotCounted() {
        User viewer = user(), first = user();
        Connection chat = connect(viewer, first);
        note(chat, first);
        chat.setStatus(ConnectionStatus.PAUSED);
        assertThat(unread(viewer)).isEqualTo(1);
        chat.setStatus(ConnectionStatus.ENDED);
        assertThat(unread(viewer)).isZero();
    }

    private int unread(User user) {
        return messages.findUnreadConversations(user.getId(), MessageChannel.MAIN,
                java.util.List.of(ConnectionStatus.ACTIVE, ConnectionStatus.PAUSED)).size();
    }

    private User user() {
        String name = "test_" + UUID.randomUUID().toString().substring(0, 8);
        return em.persist(User.builder().username(name).email(name + "@example.test")
                .fullName(name).passwordHash("x").build());
    }

    private Connection connect(User a, User b) {
        return em.persist(Connection.builder().userA(a).userB(b).initiatedBy(a)
                .status(ConnectionStatus.ACTIVE).build());
    }

    private Message note(Connection connection, User sender) {
        return em.persist(Message.builder().connection(connection).sender(sender).content("hello").build());
    }
}
