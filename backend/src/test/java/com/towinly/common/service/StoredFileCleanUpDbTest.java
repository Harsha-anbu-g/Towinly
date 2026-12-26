package com.towinly.common.service;

import com.towinly.common.persistence.AfterCommit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class StoredFileCleanUpDbTest {

    @MockitoBean S3Client fileStore;
    @Autowired S3Service s3Service;
    @Autowired StoredFileCleanUp cleanUp;
    @Autowired JdbcTemplate sql;
    @Autowired TransactionTemplate transactions;
    @Value("${aws.s3.bucket:towin-photos}") String bucket;

    private final UUID owner = UUID.randomUUID();
    private final String key = "documents/" + owner + "/" + UUID.randomUUID() + ".pdf";
    private final Set<String> gone = ConcurrentHashMap.newKeySet();
    private volatile boolean storeIsDown;
    private volatile boolean askedInsideATransaction;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void fakeFileStore() {
        when(fileStore.deleteObject(any(Consumer.class))).thenAnswer(call -> {
            askedInsideATransaction |= TransactionSynchronizationManager.isActualTransactionActive();
            if (storeIsDown) throw new IllegalStateException("503 slow down " + owner);
            DeleteObjectRequest.Builder request = DeleteObjectRequest.builder();
            ((Consumer<DeleteObjectRequest.Builder>) call.getArgument(0)).accept(request);
            assertThat(request.build().bucket()).isEqualTo(bucket);
            gone.add(request.build().key());
            return null;
        });
    }

    @Test
    void aFileTheStoreRefusesIsKeptAndDeletedOnALaterTry() {
        storeIsDown = true;
        s3Service.deleteFile(owner, url());
        waitUntil(() -> tries() == 1);

        cleanUp.tryAgain();
        assertThat(tries()).isEqualTo(2);

        storeIsDown = false;
        cleanUp.tryAgain();
        assertThat(gone).contains(key);
        assertThat(tries()).isZero();
    }

    @Test
    void theHourlyJobStopsAfterTheLastTryAndSaysSoWithoutNamingAnybody(CapturedOutput log) {
        storeIsDown = true;
        sql.update("INSERT INTO files_to_delete (file_key, tries) VALUES (?, ?)", key, StoredFileCleanUp.MAX_TRIES - 1);

        cleanUp.tryAgain();
        assertThat(log).contains("Gave up deleting 1 stored files").doesNotContain(owner.toString());

        cleanUp.tryAgain();
        assertThat(tries()).isEqualTo(StoredFileCleanUp.MAX_TRIES);
        sql.update("DELETE FROM files_to_delete WHERE file_key = ?", key);
    }

    @Test
    void theFileGoesOnlyOnceTheSaveIsFinalAndNeverInsideATransaction() {
        transactions.executeWithoutResult(tx -> {
            s3Service.deleteFile(owner, url());
            tx.setRollbackOnly();
        });
        assertThat(gone).isEmpty();

        transactions.executeWithoutResult(tx -> {
            s3Service.deleteFile(owner, url());
            assertThat(gone).isEmpty();
        });
        waitUntil(() -> gone.contains(key));
        assertThat(askedInsideATransaction).isFalse();
    }

    @Test
    void aCallerThatAlreadyWaitsForTheSaveIsNotForgotten() {
        transactions.executeWithoutResult(tx -> AfterCommit.run(() -> s3Service.deleteFile(owner, url())));

        waitUntil(() -> gone.contains(key));
        assertThat(askedInsideATransaction).isFalse();
    }

    @Test
    void somebodyElsesFileIsNeverPutOnTheList() {
        storeIsDown = true;
        s3Service.deleteFile(UUID.randomUUID(), url());

        assertThat(tries()).isZero();
    }

    private String url() {
        return "https://" + bucket + ".s3.us-east-1.amazonaws.com/" + key;
    }

    private int tries() {
        return sql.queryForList("SELECT tries FROM files_to_delete WHERE file_key = ?", Integer.class, key)
                .stream().findFirst().orElse(0);
    }

    private static void waitUntil(java.util.function.BooleanSupplier done) {
        long end = System.nanoTime() + 5_000_000_000L;
        while (!done.getAsBoolean() && System.nanoTime() < end) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
        assertThat(done.getAsBoolean()).isTrue();
    }
}
