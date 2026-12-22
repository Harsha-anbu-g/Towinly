package com.towinly.common.service;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * Removes the hidden details a camera writes into a photo (place, device, time). Only the
 * parts that draw the picture are kept, plus which way up it is. The picture is untouched.
 */
public final class ImageMetadata {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
    private static final byte[] EXIF_HEADER = {'E', 'x', 'i', 'f', 0, 0};
    private static final Set<String> PNG_PICTURE_CHUNKS = Set.of("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA",
            "cHRM", "sRGB", "iCCP", "sBIT", "bKGD", "pHYs", "hIST", "cICP", "mDCV", "cLLI", "acTL", "fcTL", "fdAT");
    private static final Set<String> WEBP_PICTURE_CHUNKS = Set.of("VP8 ", "VP8L", "ANMF");
    private static final Set<String> WEBP_SUPPORT_CHUNKS = Set.of("VP8X", "ALPH", "ANIM", "ICCP");
    private static final Set<String> GIF_LOOP_BLOCKS = Set.of("NETSCAPE2.0", "ANIMEXTS1.0");
    private static final int ORIENTATION_TAG = 0x0112;
    private static final int UPRIGHT = 1;
    private static final int UNKNOWN = 0;
    private static final int WEBP_EXIF_FLAG = 0x08;
    private static final int WEBP_XMP_FLAG = 0x04;
    private static final int JFIF_BODY = 14;
    private static final int ADOBE_BODY = 12;

    private ImageMetadata() {
    }

    /** Returns the same picture without its hidden details, or throws when the bytes are not a picture we accept. */
    public static byte[] strip(byte[] file) {
        try {
            if (startsWith(file, 0, (byte) 0xFF, (byte) 0xD8, (byte) 0xFF)) return stripJpeg(file);
            if (startsWith(file, 0, PNG_SIGNATURE)) return stripPng(file);
            if (isTag(file, 0, "RIFF") && isTag(file, 8, "WEBP")) return stripWebp(file);
            if (isTag(file, 0, "GIF87a") || isTag(file, 0, "GIF89a")) return stripGif(file);
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            throw unreadable();
        }
        throw unreadable();
    }

    private static IllegalArgumentException unreadable() {
        return new IllegalArgumentException("That picture could not be read. Please try a JPG or PNG photo.");
    }

    private static byte[] stripJpeg(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        out.write(0xFF);
        out.write(0xD8);
        int orientation = jpegOrientation(in);
        boolean orientationWritten = false;
        boolean hasPicture = false;
        int at = 2;
        while (true) {
            while (at + 1 < in.length && in[at] == (byte) 0xFF && in[at + 1] == (byte) 0xFF) at++;
            boolean cutShort = at + 4 > in.length || at + 2 + u16(in, at + 2) > in.length;
            if (hasPicture && (cutShort || in[at + 1] == (byte) 0xD9)) {
                out.write(0xFF);
                out.write(0xD9);
                return out.toByteArray();
            }
            if (cutShort || in[at] != (byte) 0xFF) throw new IllegalArgumentException("marker expected");
            int marker = in[at + 1] & 0xFF;
            int length = u16(in, at + 2);
            if (length < 2) throw new IllegalArgumentException("segment too short");
            int end = at + 2 + length;
            boolean isAppSegment = marker >= 0xE0 && marker <= 0xEF;
            if (!isAppSegment && !orientationWritten) {
                if (orientation > UPRIGHT) writeJpegOrientation(out, orientation);
                orientationWritten = true;
            }
            writeJpegSegment(out, in, at, marker, end);
            at = end;
            if (marker == 0xDA) {
                int scanEnd = endOfScan(in, at);
                out.write(in, at, scanEnd - at);
                at = scanEnd;
                hasPicture = true;
            }
        }
    }

    private static int jpegOrientation(byte[] in) {
        int at = 2;
        while (at + 4 <= in.length && in[at] == (byte) 0xFF && in[at + 1] != (byte) 0xDA) {
            if (in[at + 1] == (byte) 0xFF) {
                at++;
                continue;
            }
            int end = Math.min(in.length, at + 2 + u16(in, at + 2));
            if (in[at + 1] == (byte) 0xE1 && startsWith(in, at + 4, EXIF_HEADER)) {
                int found = readOrientation(in, at + 4 + EXIF_HEADER.length, end);
                if (found != UNKNOWN) return found;
            }
            if (end < at + 4) return UNKNOWN;
            at = end;
        }
        return UNKNOWN;
    }

    private static void writeJpegSegment(ByteArrayOutputStream out, byte[] in, int at, int marker, int end) {
        int body = at + 4;
        if (marker == 0xE0 && isTag(in, body, "JFIF") && end - body >= JFIF_BODY) {
            byte[] head = Arrays.copyOfRange(in, body, body + JFIF_BODY);
            head[JFIF_BODY - 2] = 0;
            head[JFIF_BODY - 1] = 0;
            writeSegment(out, marker, head);
            return;
        }
        if (marker == 0xEE && isTag(in, body, "Adobe") && end - body >= ADOBE_BODY) {
            writeSegment(out, marker, Arrays.copyOfRange(in, body, body + ADOBE_BODY));
            return;
        }
        boolean drawsThePicture = marker >= 0xC0 && marker <= 0xDF;
        boolean isColourProfile = marker == 0xE2 && isTag(in, body, "ICC_PROFILE");
        if (drawsThePicture || isColourProfile) out.write(in, at, end - at);
    }

    private static void writeSegment(ByteArrayOutputStream out, int marker, byte[] body) {
        int length = body.length + 2;
        out.write(0xFF);
        out.write(marker);
        out.write(length >> 8);
        out.write(length);
        out.write(body, 0, body.length);
    }

    private static int endOfScan(byte[] in, int from) {
        for (int i = from; i + 1 < in.length; i++) {
            if (in[i] != (byte) 0xFF) continue;
            int next = in[i + 1] & 0xFF;
            boolean partOfScan = next == 0x00 || next == 0xFF || (next >= 0xD0 && next <= 0xD7);
            if (!partOfScan) return i;
        }
        return in.length;
    }

    private static int readOrientation(byte[] in, int tiff, int end) {
        try {
            ByteBuffer b = ByteBuffer.wrap(in, tiff, end - tiff).slice();
            b.order(b.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
            int directory = b.getInt(4);
            int entries = b.getShort(directory) & 0xFFFF;
            for (int i = 0; i < entries; i++) {
                int entry = directory + 2 + i * 12;
                if ((b.getShort(entry) & 0xFFFF) != ORIENTATION_TAG) continue;
                int value = b.getShort(entry + 8) & 0xFFFF;
                return value >= UPRIGHT && value <= 8 ? value : UNKNOWN;
            }
        } catch (IndexOutOfBoundsException damagedDetails) {
            return UNKNOWN;
        }
        return UNKNOWN;
    }

    /** The smallest block that says which way up a picture is, and nothing else. */
    private static byte[] orientationOnly(int orientation) {
        return ByteBuffer.allocate(26).order(ByteOrder.BIG_ENDIAN)
                .put((byte) 'M').put((byte) 'M').putShort((short) 42).putInt(8)
                .putShort((short) 1)
                .putShort((short) ORIENTATION_TAG).putShort((short) 3).putInt(1)
                .putShort((short) orientation).putShort((short) 0)
                .putInt(0).array();
    }

    private static void writeJpegOrientation(ByteArrayOutputStream out, int orientation) {
        byte[] tiff = orientationOnly(orientation);
        writeSegment(out, 0xE1, ByteBuffer.allocate(EXIF_HEADER.length + tiff.length).put(EXIF_HEADER).put(tiff).array());
    }

    private static byte[] stripPng(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        out.write(in, 0, PNG_SIGNATURE.length);
        int orientation = pngOrientation(in);
        boolean orientationWritten = orientation <= UPRIGHT;
        boolean hasPicture = false;
        int at = PNG_SIGNATURE.length;
        while (true) {
            if (hasPicture && at + 8 > in.length) return endPng(out);
            int length = ByteBuffer.wrap(in, at, 4).getInt();
            String type = tag(in, at + 4);
            long end = (long) at + 12 + length;
            boolean isPicture = type.equals("IDAT");
            boolean cutShort = length < 0 || end > in.length;
            if (cutShort && !hasPicture && !(isPicture && length > 0 && in.length > at + 8)) {
                throw new IllegalArgumentException("chunk too long");
            }
            if (isPicture && !orientationWritten) {
                writePngChunk(out, "eXIf", orientationOnly(orientation));
                orientationWritten = true;
            }
            if (cutShort) {
                int left = Math.min(length, in.length - at - 8);
                if (isPicture && left > 0) writePngChunk(out, type, Arrays.copyOfRange(in, at + 8, at + 8 + left));
                return endPng(out);
            }
            hasPicture |= isPicture;
            if (PNG_PICTURE_CHUNKS.contains(type)) out.write(in, at, (int) end - at);
            if (type.equals("IEND")) return out.toByteArray();
            at = (int) end;
        }
    }

    private static int pngOrientation(byte[] in) {
        int at = PNG_SIGNATURE.length;
        while (at + 12 <= in.length) {
            int length = ByteBuffer.wrap(in, at, 4).getInt();
            if (length < 0 || (long) at + 12 + length > in.length) return UNKNOWN;
            if (isTag(in, at + 4, "eXIf")) return readOrientation(in, at + 8, at + 8 + length);
            at += 12 + length;
        }
        return UNKNOWN;
    }

    private static byte[] endPng(ByteArrayOutputStream out) {
        writePngChunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void writePngChunk(ByteArrayOutputStream out, String type, byte[] body) {
        byte[] typeAndBody = ByteBuffer.allocate(4 + body.length)
                .put(type.getBytes(StandardCharsets.US_ASCII)).put(body).array();
        CRC32 check = new CRC32();
        check.update(typeAndBody);
        byte[] chunk = ByteBuffer.allocate(typeAndBody.length + 8)
                .putInt(body.length).put(typeAndBody).putInt((int) check.getValue()).array();
        out.write(chunk, 0, chunk.length);
    }

    private static byte[] stripWebp(byte[] in) {
        ByteArrayOutputStream body = new ByteArrayOutputStream(in.length);
        int orientation = UNKNOWN;
        int extendedHeader = -1;
        boolean hasPicture = false;
        int at = 12;
        while (at + 8 <= in.length) {
            String type = tag(in, at);
            int size = ByteBuffer.wrap(in, at + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            long end = (long) at + 8 + size;
            if (size < 0 || end > in.length) {
                if (hasPicture) break;
                throw new IllegalArgumentException("chunk too long");
            }
            if (type.equals("EXIF") && orientation == UNKNOWN) {
                int tiff = startsWith(in, at + 8, EXIF_HEADER) ? at + 8 + EXIF_HEADER.length : at + 8;
                orientation = readOrientation(in, tiff, (int) end);
            }
            if (WEBP_PICTURE_CHUNKS.contains(type) || WEBP_SUPPORT_CHUNKS.contains(type)) {
                if (type.equals("VP8X")) extendedHeader = body.size();
                hasPicture |= WEBP_PICTURE_CHUNKS.contains(type);
                body.write(in, at, (int) end - at);
                if (size % 2 == 1) body.write(0);
            }
            at = (int) end + size % 2;
        }
        if (!hasPicture) throw new IllegalArgumentException("no picture inside");
        return webp(body, extendedHeader, orientation);
    }

    private static byte[] webp(ByteArrayOutputStream body, int extendedHeader, int orientation) {
        boolean turned = extendedHeader >= 0 && orientation > UPRIGHT;
        if (turned) {
            byte[] tiff = orientationOnly(orientation);
            byte[] chunk = ByteBuffer.allocate(8 + tiff.length).order(ByteOrder.LITTLE_ENDIAN)
                    .put("EXIF".getBytes(StandardCharsets.US_ASCII)).putInt(tiff.length).put(tiff).array();
            body.write(chunk, 0, chunk.length);
        }
        byte[] chunks = body.toByteArray();
        if (extendedHeader >= 0) {
            int flags = chunks[extendedHeader + 8] & ~(WEBP_EXIF_FLAG | WEBP_XMP_FLAG);
            chunks[extendedHeader + 8] = (byte) (turned ? flags | WEBP_EXIF_FLAG : flags);
        }
        return ByteBuffer.allocate(12 + chunks.length).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(4 + chunks.length)
                .put("WEBP".getBytes(StandardCharsets.US_ASCII)).put(chunks).array();
    }

    private static byte[] stripGif(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        int at = 13 + gifColours(in[10]);
        out.write(in, 0, at);
        boolean hasPicture = false;
        while (at < in.length && in[at] != 0x3B) {
            boolean isPicture = in[at] == 0x2C;
            if (!isPicture && in[at] != 0x21) {
                if (hasPicture) break;
                throw new IllegalArgumentException("block expected");
            }
            int data = isPicture ? at + 11 + gifColours(in[at + 9]) : at + 2;
            int end = endOfGifBlocks(in, data);
            if (end < 0) {
                if (!hasPicture && isPicture) hasPicture = writeCutShortGifPicture(out, in, at, data);
                if (hasPicture) break;
                throw new IllegalArgumentException("block too long");
            }
            if (isPicture || keepsGifExtension(in, at)) out.write(in, at, end - at);
            hasPicture |= isPicture;
            at = end;
        }
        if (!hasPicture) throw new IllegalArgumentException("no picture inside");
        out.write(0x3B);
        return out.toByteArray();
    }

    /** Keeps what arrived of a picture that lost its last bytes, and closes it properly. */
    private static boolean writeCutShortGifPicture(ByteArrayOutputStream out, byte[] in, int from, int data) {
        int last = data;
        while (last < in.length && last + (in[last] & 0xFF) + 1 <= in.length) last += (in[last] & 0xFF) + 1;
        int left = Math.max(0, in.length - last - 1);
        if (last == data && left == 0) return false;
        out.write(in, from, last - from);
        if (left > 0) {
            out.write(left);
            out.write(in, last + 1, left);
        }
        out.write(0);
        return true;
    }

    private static int gifColours(byte flags) {
        return (flags & 0x80) == 0 ? 0 : 3 * (1 << ((flags & 0x07) + 1));
    }

    private static int endOfGifBlocks(byte[] in, int from) {
        int at = from;
        while (at < in.length) {
            int size = in[at] & 0xFF;
            at += size + 1;
            if (size == 0) return at;
        }
        return -1;
    }

    private static boolean keepsGifExtension(byte[] in, int at) {
        if (in[at + 1] == (byte) 0xF9) return true;
        return in[at + 1] == (byte) 0xFF && in[at + 2] == 11
                && GIF_LOOP_BLOCKS.contains(new String(in, at + 3, 11, StandardCharsets.US_ASCII));
    }

    private static int u16(byte[] in, int at) {
        return ((in[at] & 0xFF) << 8) | (in[at + 1] & 0xFF);
    }

    private static String tag(byte[] in, int at) {
        return new String(in, at, 4, StandardCharsets.US_ASCII);
    }

    private static boolean isTag(byte[] in, int at, String expected) {
        return startsWith(in, at, expected.getBytes(StandardCharsets.US_ASCII));
    }

    private static boolean startsWith(byte[] in, int at, byte... expected) {
        if (at + expected.length > in.length) return false;
        for (int i = 0; i < expected.length; i++) if (in[at + i] != expected[i]) return false;
        return true;
    }
}
