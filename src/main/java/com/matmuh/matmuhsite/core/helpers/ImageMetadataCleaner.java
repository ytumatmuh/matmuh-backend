package com.matmuh.matmuhsite.core.helpers;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.zip.CRC32;

// Görseli çözüp yeniden kodlamaz, kapsayıcıdan meta veri bloklarını atar. ImageIO ile yeniden kodlamak
// EXIF yönünü ve GIF animasyonunu kaybediyor, JPEG kalitesini düşürüyor, WebP'yi hiç okuyamıyordu.
// Korunacaklar sayılır, gerisi atılır: tanımadığımız bir blok konum taşıyabilir.
public final class ImageMetadataCleaner {

    private static final int NORMAL_ORIENTATION = 1;

    private static final Set<String> PNG_ANCILLARY = Set.of(
            "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "cICP", "mDCV", "cLLI", "sBIT", "bKGD", "hIST", "pHYs", "sPLT",
            "acTL", "fcTL", "fdAT");

    private static final Set<String> WEBP_CHUNKS = Set.of("VP8X", "VP8 ", "VP8L", "ALPH", "ANIM", "ANMF", "ICCP");

    private static final Set<String> GIF_APPLICATIONS = Set.of("NETSCAPE2.0", "ANIMEXTS1.0", "ICCRGBG1012");

    private ImageMetadataCleaner() {}

    // Boş sonuç: biçim tanınmadı ya da dosya bozuk, güvenle temizlenemez.
    public static Optional<byte[]> clean(byte[] image) {
        try {
            if (startsWith(image, 0, "\u00FF\u00D8")) {
                return Optional.of(cleanJpeg(image));
            }
            if (startsWith(image, 0, "\u0089PNG\r\n\u001A\n")) {
                return Optional.of(cleanPng(image));
            }
            if (startsWith(image, 0, "RIFF") && startsWith(image, 8, "WEBP")) {
                return Optional.of(cleanWebp(image));
            }
            if (startsWith(image, 0, "GIF87a") || startsWith(image, 0, "GIF89a")) {
                return Optional.of(cleanGif(image));
            }
            return Optional.empty();
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static byte[] cleanJpeg(byte[] image) {
        var out = new ByteArrayOutputStream(image.length);
        out.write(image, 0, 2);
        var position = 2;
        var exifSeen = false;

        while (true) {
            while ((image[position] & 0xFF) != 0xFF) {
                position++;
            }
            while ((image[position] & 0xFF) == 0xFF) {
                position++;
            }
            var marker = image[position++] & 0xFF;
            if (marker == 0) {
                continue;
            }
            // Dosya sonundan (EOI) sonrası kopyalanmaz: telefonlar oraya kendi EXIF'i olan ikinci bir
            // görsel ya da video ekliyor.
            if (marker == 0xD9) {
                writeMarker(out, marker);
                return out.toByteArray();
            }
            if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                writeMarker(out, marker);
                continue;
            }

            var length = (image[position] & 0xFF) << 8 | (image[position + 1] & 0xFF);
            var end = checkedEnd(image, position, length);
            if (keepJpegSegment(image, marker, position + 2)) {
                writeMarker(out, marker);
                out.write(image, position, length);
            } else if (marker == 0xE1 && !exifSeen && startsWith(image, position + 2, "Exif\0")) {
                exifSeen = true;
                var orientation = orientationOf(image, position + 8, end);
                if (orientation != NORMAL_ORIENTATION) {
                    var exif = orientationOnlyTiff(orientation);
                    writeMarker(out, marker);
                    out.writeBytes(new byte[]{0, (byte) (exif.length + 8), 'E', 'x', 'i', 'f', 0, 0});
                    out.writeBytes(exif);
                }
            }
            position = end;

            if (marker == 0xDA) {
                while (position < image.length && !isMarker(image, position)) {
                    position++;
                }
                out.write(image, end, position - end);
                // Yarım kalmış dosyayı tarayıcı çizebildiği yere kadar çiziyor; öyle kalsın.
                if (position == image.length) {
                    return out.toByteArray();
                }
            }
        }
    }

    private static boolean keepJpegSegment(byte[] image, int marker, int payload) {
        return switch (marker) {
            case 0xE0 -> startsWith(image, payload, "JFIF\0");
            case 0xE2 -> startsWith(image, payload, "ICC_PROFILE\0");
            case 0xEE -> startsWith(image, payload, "Adobe");
            case 0xFE -> false;
            default -> marker < 0xE0 || marker > 0xEF;
        };
    }

    private static boolean isMarker(byte[] image, int position) {
        if ((image[position] & 0xFF) != 0xFF || position + 1 == image.length) {
            return false;
        }
        var next = image[position + 1] & 0xFF;
        return next != 0x00 && next != 0xFF && !(next >= 0xD0 && next <= 0xD7);
    }

    private static void writeMarker(ByteArrayOutputStream out, int marker) {
        out.write(0xFF);
        out.write(marker);
    }

    private static byte[] cleanPng(byte[] image) {
        var out = new ByteArrayOutputStream(image.length);
        out.write(image, 0, 8);
        var position = 8;

        while (true) {
            var length = Integer.toUnsignedLong(ByteBuffer.wrap(image).getInt(position));
            var type = text(image, position + 4, 4);
            var end = checkedEnd(image, position, 12 + length);
            var critical = Character.isUpperCase(type.charAt(0));

            if (critical || PNG_ANCILLARY.contains(type)) {
                out.write(image, position, end - position);
            } else if ("eXIf".equals(type)) {
                var orientation = orientationOf(image, position + 8, end - 4);
                if (orientation != NORMAL_ORIENTATION) {
                    writePngChunk(out, type, orientationOnlyTiff(orientation));
                }
            }
            if ("IEND".equals(type)) {
                return out.toByteArray();
            }
            position = end;
        }
    }

    private static void writePngChunk(ByteArrayOutputStream out, String type, byte[] data) {
        var typeAndData = ByteBuffer.allocate(4 + data.length)
                .put(type.getBytes(StandardCharsets.ISO_8859_1)).put(data).array();
        var crc = new CRC32();
        crc.update(typeAndData);
        out.writeBytes(ByteBuffer.allocate(8 + typeAndData.length)
                .putInt(data.length).put(typeAndData).putInt((int) crc.getValue()).array());
    }

    private static byte[] cleanWebp(byte[] image) {
        var source = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        var riffEnd = checkedEnd(image, 8, Integer.toUnsignedLong(source.getInt(4)));
        var out = new ByteArrayOutputStream(image.length);
        out.write(image, 0, 12);
        var extended = startsWith(image, 12, "VP8X");
        var orientation = NORMAL_ORIENTATION;
        var position = 12;

        while (position < riffEnd) {
            var type = text(image, position, 4);
            var length = Integer.toUnsignedLong(source.getInt(position + 4));
            var end = checkedEnd(image, position, 8 + length);
            if (WEBP_CHUNKS.contains(type)) {
                writeWebpChunk(out, image, position, end);
            } else if (extended && "EXIF".equals(type) && orientation == NORMAL_ORIENTATION) {
                var tiff = position + 8 + (startsWith(image, position + 8, "Exif\0\0") ? 6 : 0);
                orientation = orientationOf(image, tiff, end);
                if (orientation != NORMAL_ORIENTATION) {
                    var exif = orientationOnlyTiff(orientation);
                    var chunk = ByteBuffer.allocate(8 + exif.length).order(ByteOrder.LITTLE_ENDIAN)
                            .put("EXIF".getBytes(StandardCharsets.ISO_8859_1)).putInt(exif.length).put(exif).array();
                    writeWebpChunk(out, chunk, 0, chunk.length);
                }
            }
            position = end + (int) (length & 1);
        }

        var cleaned = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
        cleaned.putInt(4, cleaned.capacity() - 8);
        if (extended) {
            var exifFlag = orientation != NORMAL_ORIENTATION ? 0x08 : 0;
            cleaned.put(20, (byte) (cleaned.get(20) & ~0x0C | exifFlag));
        }
        return cleaned.array();
    }

    private static void writeWebpChunk(ByteArrayOutputStream out, byte[] source, int start, int end) {
        out.write(source, start, end - start);
        if ((end - start) % 2 != 0) {
            out.write(0);
        }
    }

    private static byte[] cleanGif(byte[] image) {
        var out = new ByteArrayOutputStream(image.length);
        var position = 13 + gifColorTable(image[10]);
        out.write(image, 0, position);

        while (position < image.length) {
            var start = position;
            var introducer = image[position];
            if (introducer == ';') {
                break;
            }
            var keep = true;
            if (introducer == ',') {
                position = afterGifSubBlocks(image, position + 11 + gifColorTable(image[position + 9]));
            } else if (introducer == '!') {
                var label = image[position + 1] & 0xFF;
                keep = switch (label) {
                    case 0xF9, 0x01 -> true;
                    case 0xFF -> GIF_APPLICATIONS.contains(text(image, position + 3, 11));
                    default -> false;
                };
                position = afterGifSubBlocks(image, position + 2);
            } else {
                throw new IllegalArgumentException("Unknown GIF block");
            }
            if (keep) {
                out.write(image, start, position - start);
            }
        }
        out.write(';');
        return out.toByteArray();
    }

    private static int gifColorTable(byte flags) {
        return (flags & 0x80) == 0 ? 0 : 3 << ((flags & 0x07) + 1);
    }

    private static int afterGifSubBlocks(byte[] image, int position) {
        while (image[position] != 0) {
            position += 1 + (image[position] & 0xFF);
        }
        return position + 1;
    }

    private static int orientationOf(byte[] image, int start, int end) {
        try {
            var tiff = ByteBuffer.wrap(image, start, end - start).slice();
            if (tiff.get(0) == 'I') {
                tiff.order(ByteOrder.LITTLE_ENDIAN);
            }
            var directory = tiff.getInt(4);
            var entries = tiff.getShort(directory) & 0xFFFF;
            for (var i = 0; i < entries; i++) {
                var entry = directory + 2 + i * 12;
                if (tiff.getShort(entry) == 0x0112) {
                    var value = tiff.getShort(entry + 8);
                    return value >= 1 && value <= 8 ? value : NORMAL_ORIENTATION;
                }
            }
            return NORMAL_ORIENTATION;
        } catch (IndexOutOfBoundsException e) {
            return NORMAL_ORIENTATION;
        }
    }

    private static byte[] orientationOnlyTiff(int orientation) {
        return ByteBuffer.allocate(26)
                .put((byte) 'M').put((byte) 'M').putShort((short) 42).putInt(8)
                .putShort((short) 1)
                .putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0)
                .putInt(0)
                .array();
    }

    private static int checkedEnd(byte[] image, int start, long length) {
        var end = start + length;
        if (length < 2 || end > image.length) {
            throw new IllegalArgumentException("Block exceeds the file");
        }
        return (int) end;
    }

    private static boolean startsWith(byte[] image, int offset, String prefix) {
        return image.length >= offset + prefix.length() && text(image, offset, prefix.length()).equals(prefix);
    }

    private static String text(byte[] image, int offset, int length) {
        return new String(image, offset, length, StandardCharsets.ISO_8859_1);
    }
}
