package com.towinly.common.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class S3ServiceOwnershipTest {

    private static final String HOST = "https://towin-uploads.s3.us-east-1.amazonaws.com/";

    private final UUID me = UUID.randomUUID();
    private final UUID someoneElse = UUID.randomUUID();
    private final S3Client client = mock(S3Client.class);
    private final S3Presigner presigner = S3Presigner.builder().region(Region.US_EAST_1)
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
            .build();
    private final S3Service service = new S3Service(client, presigner,
            new OutsideCalls(Runnable::run), new StoredFileCleanUp(client, mock(JdbcTemplate.class)));

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "bucket", "towin-uploads");
        ReflectionTestUtils.setField(service, "region", "us-east-1");
    }

    @Test
    @SuppressWarnings("unchecked")
    void deletesAFileItsOwnerUploaded() {
        service.deleteFile(me, HOST + "photos/" + me + "/a.jpg");
        verify(client).deleteObject(any(Consumer.class));
    }

    @Test
    void neverDeletesAnotherMembersFile() {
        service.deleteFile(me, HOST + "documents/" + someoneElse + "/id.pdf");
        service.deleteFile(me, HOST + "photos/" + me + "/../" + someoneElse + "/a.jpg");
        service.deleteFile(me, "https://evil.example/towin-uploads.s3.us-east-1.amazonaws.com/photos/" + me + "/a.jpg");
        service.deleteFile(me, null);
        verifyNoInteractions(client);
    }

    @Test
    void anIdDocumentLinkLastsAnHourAndAPhotoLinkAWeek() {
        assertThat(service.presignedUrl(HOST + "documents/" + me + "/id.pdf")).contains("X-Amz-Expires=3600");
        assertThat(service.presignedUrl(HOST + "photos/" + me + "/a.jpg")).contains("X-Amz-Expires=604800");
    }

    @Test
    void anAddressDressedUpAsOursIsNotOurs() {
        String mine = "photos/" + me + "/a.jpg";
        for (String fake : new String[]{
                "https://towin-uploads.s3.x@evil.com#.amazonaws.com/" + mine,
                "https://towin-uploads.s3.x@evil.com?.amazonaws.com/" + mine,
                "https://towin-uploads.s3.us-east-1.amazonaws.com:8443/" + mine,
                "https://towin-uploads.s3.evil.com/x.amazonaws.com/" + mine,
                "https://towin-uploads.s3.a.b.amazonaws.com/" + mine,
                "http://towin-uploads.s3.us-east-1.amazonaws.com/" + mine,
                HOST + mine + "#x", "not an address", "https://", HOST}) {
            assertThat(service.isUploadedBy(me, fake)).as(fake).isFalse();
        }
        assertThat(service.isUploadedBy(me, HOST + mine)).isTrue();
        assertThat(service.isUploadedBy(me, service.presignedUrl(HOST + mine))).isTrue();
    }

    @Test
    void signsNothingOutsideOurOwnBucket() {
        String foreign = "https://evil.example/?x=towin-uploads.s3.us-east-1.amazonaws.com/documents/" + someoneElse + "/id.pdf";
        assertThat(service.presignedUrl(foreign)).isEqualTo(foreign);
    }
}
