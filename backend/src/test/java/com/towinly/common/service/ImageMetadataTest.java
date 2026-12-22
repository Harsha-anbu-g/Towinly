package com.towinly.common.service;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageMetadataTest {

    private static final String SECRET = "GPS-45.4771,-73.6133";

    @Test
    void takesTheLocationOutOfAJpegAndLeavesThePicture() throws IOException {
        byte[] jpeg = picture("jpg");
        byte[] withExif = insertAt(jpeg, 2, segment(0xE1, exif(6, SECRET)));

        byte[] clean = ImageMetadata.strip(withExif);

        assertThat(text(withExif)).contains(SECRET);
        assertThat(text(clean)).doesNotContain(SECRET);
        assertThat(sizeOf(clean)).isEqualTo("40x30");
    }

    @Test
    void keepsWhichWayUpAJpegIs() throws IOException {
        byte[] clean = ImageMetadata.strip(insertAt(picture("jpg"), 2, segment(0xE1, exif(6, SECRET))));

        int at = text(clean).indexOf("Exif\0\0");
        assertThat(at).isPositive();
        ByteBuffer tiff = ByteBuffer.wrap(clean, at + 6, clean.length - at - 6).slice();
        tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int entry = tiff.getInt(4) + 2;
        assertThat(tiff.getShort(entry)).isEqualTo((short) 0x0112);
        assertThat(tiff.getShort(entry + 8)).isEqualTo((short) 6);
    }

    @Test
    void dropsAnythingAddedAfterTheEndOfAJpeg() throws IOException {
        byte[] jpeg = picture("jpg");
        byte[] clean = ImageMetadata.strip(insertAt(jpeg, jpeg.length, SECRET.getBytes(StandardCharsets.UTF_8)));

        assertThat(text(clean)).doesNotContain(SECRET);
        assertThat(sizeOf(clean)).isEqualTo("40x30");
    }

    @Test
    void takesTextAndExifOutOfAPng() throws IOException {
        byte[] png = picture("png");
        byte[] marked = insertAt(insertAt(png, 33, chunk("eXIf", SECRET)), 33, chunk("tEXt", SECRET));

        byte[] clean = ImageMetadata.strip(marked);

        assertThat(text(clean)).doesNotContain(SECRET);
        assertThat(sizeOf(clean)).isEqualTo("40x30");
    }

    @Test
    void keepsWhichWayUpEvenBehindACommentOrASecondBlock() throws IOException {
        byte[] first = segment(0xE1, exif(6, SECRET));
        byte[] comment = segment(0xFE, SECRET.getBytes(StandardCharsets.UTF_8));
        byte[] secondWithoutIt = segment(0xE1, exif(0, SECRET));

        byte[] behindComment = ImageMetadata.strip(insertAt(insertAt(picture("jpg"), 2, first), 2, comment));
        byte[] twoBlocks = ImageMetadata.strip(insertAt(insertAt(picture("jpg"), 2, secondWithoutIt), 2, first));

        for (byte[] clean : new byte[][]{behindComment, twoBlocks}) {
            assertThat(orientationIn(clean, text(clean).indexOf("Exif\0\0") + 6)).isEqualTo(6);
            assertThat(text(clean)).doesNotContain(SECRET);
            assertThat(sizeOf(clean)).isEqualTo("40x30");
        }
    }

    @Test
    void keepsWhichWayUpAPngIs() throws IOException {
        String tiff = new String(exif(6, SECRET), 6, 26 + SECRET.length(), StandardCharsets.ISO_8859_1);
        byte[] clean = ImageMetadata.strip(insertAt(picture("png"), 33, chunk("eXIf", tiff)));

        assertThat(orientationIn(clean, text(clean).indexOf("eXIf") + 4)).isEqualTo(6);
        assertThat(text(clean).indexOf("eXIf")).isLessThan(text(clean).indexOf("IDAT"));
        assertThat(text(clean)).doesNotContain(SECRET);
        assertThat(sizeOf(clean)).isEqualTo("40x30");
    }

    @Test
    void keepsAPhotoThatLostItsLastBytes() throws IOException {
        byte[] whole = picture("jpg");
        for (int missing : new int[]{1, 2, 10}) {
            byte[] clean = ImageMetadata.strip(java.util.Arrays.copyOf(whole, whole.length - missing));
            assertThat(clean).endsWith((byte) 0xFF, (byte) 0xD9);
            assertThat(sizeOf(clean)).isEqualTo("40x30");
        }
    }

    @Test
    void cleansAWebpAndForgivesExtraBytesAtItsEnd() {
        byte[] tiff = java.util.Arrays.copyOfRange(exif(6, SECRET), 6, 32 + SECRET.length());
        byte[] extended = riffChunk("VP8X", new byte[]{0x0C, 0, 0, 0, 39, 0, 0, 29, 0, 0});
        byte[] body = ByteBuffer.allocate(4096).put(extended).put(riffChunk("VP8 ", new byte[]{1, 2, 3}))
                .put(riffChunk("EXIF", tiff)).put(riffChunk("junk", SECRET.getBytes(StandardCharsets.UTF_8)))
                .put("trailing bytes".getBytes(StandardCharsets.UTF_8)).array();
        byte[] webp = ByteBuffer.allocate(12 + body.length).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.UTF_8)).putInt(body.length + 4)
                .put("WEBP".getBytes(StandardCharsets.UTF_8)).put(body).array();

        byte[] clean = ImageMetadata.strip(webp);

        assertThat(text(clean)).doesNotContain(SECRET).doesNotContain("trailing").doesNotContain("junk");
        assertThat(clean[20]).isEqualTo((byte) 0x08);
        assertThat(orientationIn(clean, text(clean).indexOf("EXIF") + 8)).isEqualTo(6);
        assertThat(ByteBuffer.wrap(clean, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt()).isEqualTo(clean.length - 8);
    }

    @Test
    void takesCommentsOutOfAGifAndRefusesAFakeOne() throws IOException {
        byte[] gif = picture("gif");
        int afterHeader = 13 + ((gif[10] & 0x80) == 0 ? 0 : 3 * (1 << ((gif[10] & 7) + 1)));
        byte[] comment = ByteBuffer.allocate(SECRET.length() + 4).put((byte) 0x21).put((byte) 0xFE)
                .put((byte) SECRET.length()).put(SECRET.getBytes(StandardCharsets.UTF_8)).put((byte) 0).array();

        byte[] clean = ImageMetadata.strip(insertAt(gif, afterHeader, comment));

        assertThat(clean).isEqualTo(gif);
        assertThatThrownBy(() -> ImageMetadata.strip("GIF89a<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesAFileThatIsNotAPicture() {
        assertThatThrownBy(() -> ImageMetadata.strip("<html>hello</html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("That picture could not be read");
        assertThatThrownBy(() -> ImageMetadata.strip(new byte[0])).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesAPictureCutShortInsteadOfFailingOddly() throws IOException {
        for (String kind : new String[]{"jpg", "png"}) {
            byte[] whole = picture(kind);
            for (int length = 0; length < whole.length; length += 7) {
                byte[] part = java.util.Arrays.copyOf(whole, length);
                try {
                    ImageMetadata.strip(part);
                } catch (IllegalArgumentException expected) {
                    assertThat(expected).hasMessageStartingWith("That picture could not be read");
                }
            }
        }
    }

    private static int orientationIn(byte[] file, int at) {
        ByteBuffer tiff = ByteBuffer.wrap(file, at, file.length - at).slice();
        tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        return tiff.getShort(tiff.getInt(4) + 10);
    }

    private static byte[] riffChunk(String type, byte[] data) {
        return ByteBuffer.allocate(8 + data.length + data.length % 2).order(ByteOrder.LITTLE_ENDIAN)
                .put(type.getBytes(StandardCharsets.UTF_8)).putInt(data.length).put(data).array();
    }

    private static byte[] picture(String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), format, out);
        return out.toByteArray();
    }

    private static String sizeOf(byte[] image) throws IOException {
        BufferedImage read = ImageIO.read(new ByteArrayInputStream(image));
        return read.getWidth() + "x" + read.getHeight();
    }

    private static byte[] exif(int orientation, String extra) {
        ByteBuffer b = ByteBuffer.allocate(6 + 26 + extra.length()).order(ByteOrder.LITTLE_ENDIAN);
        b.put("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1));
        b.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
        b.putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1)
                .putShort((short) orientation).putShort((short) 0).putInt(0);
        b.put(extra.getBytes(StandardCharsets.ISO_8859_1));
        return b.array();
    }

    private static byte[] segment(int marker, byte[] body) {
        return ByteBuffer.allocate(body.length + 4)
                .put((byte) 0xFF).put((byte) marker).putShort((short) (body.length + 2)).put(body).array();
    }

    private static byte[] chunk(String type, String body) {
        byte[] data = body.getBytes(StandardCharsets.ISO_8859_1);
        CRC32 crc = new CRC32();
        crc.update(type.getBytes(StandardCharsets.ISO_8859_1));
        crc.update(data);
        return ByteBuffer.allocate(data.length + 12).putInt(data.length)
                .put(type.getBytes(StandardCharsets.ISO_8859_1)).put(data).putInt((int) crc.getValue()).array();
    }

    private static byte[] insertAt(byte[] whole, int at, byte[] piece) {
        return ByteBuffer.allocate(whole.length + piece.length)
                .put(whole, 0, at).put(piece).put(whole, at, whole.length - at).array();
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    @Test
    void keepsAPngOrGifThatLostItsLastBytes() throws IOException {
        for (String kind : new String[]{"png", "gif"}) {
            byte[] whole = picture(kind);
            for (int missing : new int[]{1, 2, 3, 11, 12, 13, 17}) {
                byte[] clean = ImageMetadata.strip(java.util.Arrays.copyOf(whole, whole.length - missing));
                assertThat(sizeWithoutPixels(clean)).as(kind + " missing " + missing).isEqualTo("40x30");
                assertThat(ImageMetadata.strip(clean)).as(kind + " missing " + missing).isEqualTo(clean);
            }
            assertThat(ImageMetadata.strip(whole)).isEqualTo(whole);
        }
    }

    @Test
    void aPngWithoutItsEndStillDraws() throws IOException {
        byte[] whole = picture("png");
        for (int missing = 1; missing <= 12; missing++) {
            assertThat(ImageMetadata.strip(java.util.Arrays.copyOf(whole, whole.length - missing))).isEqualTo(whole);
        }
    }

    private static String sizeWithoutPixels(byte[] image) throws IOException {
        try (javax.imageio.stream.ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(image))) {
            javax.imageio.ImageReader reader = ImageIO.getImageReaders(in).next();
            reader.setInput(in);
            return reader.getWidth(0) + "x" + reader.getHeight(0);
        }
    }
}
