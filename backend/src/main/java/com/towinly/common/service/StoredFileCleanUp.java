package com.towinly.common.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.List;

/** Deletes stored files. Each is written to files_to_delete (V74) with the save, leaves it once it is gone, and is tried again every hour until then. */
@Slf4j
@Component
@RequiredArgsConstructor
public class StoredFileCleanUp {

    /** Three days of hourly tries. */
    static final int MAX_TRIES = 72;
    private static final int FILES_PER_RUN = 100;

    private final S3Client s3Client;
    private final JdbcTemplate jdbc;

    @Value("${aws.s3.bucket:towin-photos}")
    private String bucket;

    /** Call it with a key whose owner was checked. In a transaction it is kept or undone with the save. */
    void remember(String key) {
        jdbc.update("INSERT INTO files_to_delete (file_key) VALUES (?) ON CONFLICT DO NOTHING", key);
    }

    /** Call it outside a transaction: the file store can be slow. */
    void delete(String key) {
        if (deleted(key)) forget(key);
    }

    private void forget(String key) {
        jdbc.update("DELETE FROM files_to_delete WHERE file_key = ?", key);
    }

    @Scheduled(fixedDelay = 60 * 60 * 1000L, initialDelay = 5 * 60 * 1000L)
    public void tryAgain() {
        List<String> keys = jdbc.queryForList("SELECT file_key FROM files_to_delete WHERE tries < ? "
                + "ORDER BY tries, added_at LIMIT ?", String.class, MAX_TRIES, FILES_PER_RUN);
        int givenUp = 0;
        for (String key : keys) {
            if (deleted(key)) {
                forget(key);
            } else {
                givenUp += (int) jdbc.queryForList("UPDATE files_to_delete SET tries = tries + 1 "
                        + "WHERE file_key = ? RETURNING tries", Integer.class, key).stream()
                        .filter(tries -> tries >= MAX_TRIES).count();
            }
        }
        if (givenUp > 0) {
            log.error("Gave up deleting {} stored files after {} tries. They are listed in files_to_delete.",
                    givenUp, MAX_TRIES);
        }
    }

    private boolean deleted(String key) {
        try {
            s3Client.deleteObject(b -> b.bucket(bucket).key(key));
            return true;
        } catch (RuntimeException e) {
            log.warn("The file store did not delete a file: {}", e.getClass().getSimpleName());
            return false;
        }
    }
}
