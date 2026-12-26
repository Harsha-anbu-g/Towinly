package com.towinly.common;

import com.towinly.account.AccountService;
import com.towinly.admin.AdminService;
import com.towinly.block.service.BlockService;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.MessageChannel;
import com.towinly.common.enums.NeedCategory;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.connection.dto.ConnectionRequest;
import com.towinly.connection.dto.ConnectionResponse;
import com.towinly.connection.dto.RespondToConnectionRequest;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.connection.service.ConnectionService;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.family.service.FamilyService;
import com.towinly.family.service.FamilyStandingService;
import com.towinly.messaging.dto.MessageRequest;
import com.towinly.messaging.repository.MessageRepository;
import com.towinly.messaging.service.MessageService;
import com.towinly.need.dto.NeedRequest;
import com.towinly.need.entity.Need;
import com.towinly.need.entity.NeedApplication;
import com.towinly.need.repository.NeedApplicationRepository;
import com.towinly.need.repository.NeedRepository;
import com.towinly.need.service.NeedService;
import com.towinly.trust.service.TrustService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** People, friendships and requests on the real database, for the tests that need many of them. */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class DbPeople {

    protected static final MessageChannel MAIN = MessageChannel.MAIN;
    protected static final MessageChannel UPDATES = MessageChannel.FAMILY_UPDATES;

    @Autowired protected JdbcTemplate sql;
    @Autowired protected TransactionTemplate transaction;
    @Autowired protected UserRepository users;
    @Autowired protected ConnectionRepository connections;
    @Autowired protected ConnectionService connectionService;
    @Autowired protected FamilyLinkRepository familyLinks;
    @Autowired protected FamilyService familyService;
    @Autowired protected FamilyStandingService standings;
    @Autowired protected MessageRepository messages;
    @Autowired protected MessageService messageService;
    @Autowired protected NeedRepository needs;
    @Autowired protected NeedApplicationRepository offers;
    @Autowired protected NeedService needService;
    @Autowired protected TrustService trustService;
    @Autowired protected AccountService accountService;
    @Autowired protected AdminService adminService;
    @Autowired protected BlockService blocks;

    protected User member(UserRole role) {
        String name = "dp" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name)
                .passwordHash("x").role(role).emailVerified(true).build());
    }

    protected Connection friendship(User a, User b, ConnectionType type, ConnectionStatus status, TrustLevel level) {
        return connections.save(Connection.builder().userA(a).userB(b).initiatedBy(a)
                .type(type).status(status).currentTrustLevel(level).build());
    }

    /** An elder's friendship with a helper that the elder shows to their family. */
    protected Connection sharedFriendship(User elder, User helper, TrustLevel level) {
        Connection shared = friendship(elder, helper, ConnectionType.SOCIAL, ConnectionStatus.ACTIVE, level);
        shared.setSharedWithFamily(true);
        return connections.save(shared);
    }

    protected FamilyLink link(User elder, User family) {
        return link(elder, family, FamilyLinkStatus.ACTIVE);
    }

    protected FamilyLink link(User elder, User family, FamilyLinkStatus status) {
        return familyLinks.save(FamilyLink.builder().elder(elder).familyUser(family).initiatedBy(family)
                .relationship("Daughter").status(status).build());
    }

    protected Connection reload(Connection connection) {
        return connections.findById(connection.getId()).orElseThrow();
    }

    protected Connection row(UUID id) {
        return connections.findById(id).orElseThrow();
    }

    protected ConnectionResponse ask(User from, User to) {
        return ask(from, to, null);
    }

    protected ConnectionResponse ask(User from, User to, String words) {
        ConnectionRequest request = new ConnectionRequest();
        request.setTargetUserId(to.getId());
        request.setRequestMessage(words);
        return connectionService.sendRequest(from.getId(), request);
    }

    protected ConnectionResponse answer(User who, UUID request, boolean yes) {
        RespondToConnectionRequest reply = new RespondToConnectionRequest();
        reply.setAccept(yes);
        return connectionService.respond(who.getId(), request, reply);
    }

    protected NeedRequest asking() {
        NeedRequest request = new NeedRequest();
        request.setTitle("Groceries");
        request.setCategory(NeedCategory.ERRANDS);
        return request;
    }

    protected UUID post(User elder) {
        return needService.postNeed(elder.getId(), asking()).getId();
    }

    /** The helper offers and the elder says yes. */
    protected UUID choose(User elder, User helper) {
        UUID needId = post(elder);
        needService.apply(helper.getId(), needId, null);
        needService.acceptHelper(elder.getId(), needId, helper.getId());
        return needId;
    }

    protected Need stored(User elder, NeedStatus status) {
        return needs.save(Need.builder().elder(elder).title("Groceries").category(NeedCategory.ERRANDS).status(status).build());
    }

    protected void offer(Need need, User helper, com.towinly.common.enums.ApplicationStatus status) {
        offers.save(NeedApplication.builder().need(need).helper(helper).status(status).build());
    }

    protected void say(UUID chat, User from, com.towinly.common.enums.MessageChannel channel, String words) {
        MessageRequest message = new MessageRequest();
        message.setContent(words);
        messageService.send(chat, from.getId(), channel, message);
    }

    /** Puts a message in a row directly, however closed the chat is. */
    protected void leaveMessage(Connection chat, User from, String words) {
        messages.save(com.towinly.messaging.entity.Message.builder().connection(chat).sender(from).content(words).build());
    }

    protected List<String> wordsIn(UUID chat) {
        return sql.queryForList("SELECT content FROM messages WHERE connection_id = ? ORDER BY created_at", String.class, chat);
    }

    /**
     * Starts the second action while the first is done but not yet saved, and gives back what the
     * second one ended with. Without a shared lock the second reads what the first is about to change.
     */
    protected Throwable overlapping(Runnable first, Runnable second) {
        AtomicReference<Throwable> ended = new AtomicReference<>();
        Thread later = new Thread(() -> {
            try {
                second.run();
            } catch (Throwable refused) {
                ended.set(refused);
            }
        });
        transaction.executeWithoutResult(open -> {
            first.run();
            connections.flush();
            later.start();
            try {
                later.join(500);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        try {
            later.join(20_000);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (later.isAlive()) throw new IllegalStateException("The two are still waiting for each other");
        return ended.get();
    }

    /** Runs both at the same moment and gives back what each ended with. */
    protected Throwable[] together(Runnable one, Runnable two) {
        Throwable[] ended = new Throwable[2];
        Runnable[] work = {one, two};
        Thread[] threads = new Thread[2];
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        for (int i = 0; i < 2; i++) {
            int n = i;
            threads[i] = new Thread(() -> {
                try {
                    start.await();
                    work[n].run();
                } catch (Throwable refused) {
                    ended[n] = refused;
                }
            });
            threads[i].start();
        }
        start.countDown();
        try {
            for (Thread thread : threads) thread.join(20_000);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        for (Throwable refused : ended) {
            if (refused != null && !(refused instanceof IllegalArgumentException) && !(refused instanceof IllegalStateException)) {
                throw new AssertionError("Refused with a server fault", refused);
            }
        }
        return ended;
    }
}
