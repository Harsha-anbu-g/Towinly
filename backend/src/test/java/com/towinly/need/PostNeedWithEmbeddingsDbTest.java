package com.towinly.need;

import com.towinly.common.entity.User;
import com.towinly.common.enums.*;
import com.towinly.common.repository.UserRepository;
import com.towinly.embedding.EmbeddingClient;
import com.towinly.embedding.EmbeddingStore;
import com.towinly.need.dto.NeedRequest;
import com.towinly.need.dto.NeedResponse;
import com.towinly.need.repository.NeedRepository;
import com.towinly.need.service.NeedService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class PostNeedWithEmbeddingsDbTest {

    @Autowired NeedService needService;
    @Autowired NeedRepository needRepository;
    @Autowired UserRepository userRepository;
    @Autowired EmbeddingStore embeddingStore;
    @MockitoBean EmbeddingClient embeddingClient;

    User elder;

    @BeforeEach
    void setUp() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        elder = userRepository.save(User.builder()
                .email("need-" + tag + "@example.com").username("need" + tag)
                .passwordHash("x").role(UserRole.ELDER).build());
        float[] vector = new float[1536];
        vector[0] = 1f;
        when(embeddingClient.embedOne(anyString())).thenReturn(Optional.of(vector));
    }

    @AfterEach
    void cleanUp() {
        needRepository.deleteAll(needRepository.findAll().stream()
                .filter(n -> n.getElder().getId().equals(elder.getId())).toList());
        userRepository.deleteById(elder.getId());
    }

    @Test
    void savesTheRequestWithEmbeddingsOff() {
        when(embeddingClient.isConfigured()).thenReturn(false);
        NeedResponse posted = needService.postNeed(elder.getId(), request());
        assertThat(needRepository.findById(posted.getId())).isPresent();
    }

    @Test
    void savesTheRequestWithEmbeddingsOn() {
        when(embeddingClient.isConfigured()).thenReturn(true);
        NeedResponse posted = needService.postNeed(elder.getId(), request());
        assertThat(needRepository.findById(posted.getId())).isPresent();
        waitForVector(posted.getId());
    }

    @Test
    void savesTheRequestEvenWhenTheSearchServiceFails() {
        when(embeddingClient.isConfigured()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenThrow(new IllegalStateException("down"));
        NeedResponse posted = needService.postNeed(elder.getId(), request());
        assertThat(needRepository.findById(posted.getId())).isPresent();
    }

    private void waitForVector(UUID needId) {
        for (int i = 0; i < 100; i++) {
            if (embeddingStore.hashes(EmbeddingStore.Kind.NEEDS).containsKey(needId)) return;
            java.util.concurrent.locks.LockSupport.parkNanos(50_000_000L);
        }
        assertThat(embeddingStore.hashes(EmbeddingStore.Kind.NEEDS)).containsKey(needId);
    }

    private NeedRequest request() {
        NeedRequest r = new NeedRequest();
        r.setTitle("A lift to the clinic");
        r.setCategory(NeedCategory.values()[0]);
        return r;
    }
}
