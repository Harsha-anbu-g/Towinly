package com.towinly.assistant.guide;

import com.towinly.embedding.EmbeddingClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Proves the migration and the nearest-neighbour query on a real Postgres with
 * pgvector. Gated like the other DB tests:
 * <pre>
 *   TOWINLY_DB_TESTS=true SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/towin_test \
 *   ./mvnw test -Dtest=GuideChunkStoreDbTest
 * </pre>
 * The local Postgres must have pgvector installed (`CREATE EXTENSION vector` must work).
 */
@SpringBootTest(properties = "embeddings.api-key=")
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class GuideChunkStoreDbTest {

    @Autowired private GuideChunkStore store;
    @Autowired private JdbcTemplate jdbc;

    private static float[] unit(int hot) {
        float[] v = new float[1536];
        v[hot] = 1f;
        return v;
    }

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM assistant_guide_chunks");
    }

    @Test
    void nearestReturnsTheClosestChunkFirst_andDeleteKeepsOnlyTheNamedHashes() {
        GuideChunk a = new GuideChunk("start", "what", "Start / What", List.of("elder"), "A", GuideChunk.sha256("A"));
        GuideChunk b = new GuideChunk("start", "how", "Start / How", List.of("helper"), "B", GuideChunk.sha256("B"));
        store.insert(a, unit(0));
        store.insert(b, unit(1));
        assertThat(store.hashes()).containsExactlyInAnyOrder(a.hash(), b.hash());

        float[] nearA = unit(0);
        nearA[1] = 0.2f;
        assertThat(store.nearest(nearA, 2)).extracting(GuideChunk::text).containsExactly("A", "B");
        assertThat(store.nearest(nearA, 1).get(0).roles()).containsExactly("elder");

        assertThat(store.deleteAllExcept(Set.of(b.hash()))).isEqualTo(1);
        assertThat(store.hashes()).containsExactly(b.hash());
    }

    @Test
    void afterADeployWithACorrectedPassage_onlyTheNewWordsAreFound() {
        GuideChunk old = new GuideChunk("start", "signin", "Start / Getting in", List.of("elder"), "Old words", GuideChunk.sha256("Old words"));
        GuideChunk corrected = new GuideChunk("start", "signin", "Start / Getting in", List.of("elder"), "New words", GuideChunk.sha256("New words"));
        EmbeddingClient embeddings = mock(EmbeddingClient.class);
        when(embeddings.isConfigured()).thenReturn(true);
        when(embeddings.embed(anyList())).thenReturn(Optional.of(List.of(unit(0))));
        new GuideIndexer(embeddings, store, () -> List.of(old)).run(null);

        new GuideIndexer(embeddings, store, () -> List.of(corrected)).run(null);

        assertThat(store.nearest(unit(0), 5)).extracting(GuideChunk::text).containsExactly("New words");
    }
}
