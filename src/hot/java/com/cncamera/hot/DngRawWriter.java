package com.cncamera.hot;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Standards-compliant uncompressed 16-bit LinearRaw DNG 1.4 writer (Photometric=34892, 3x16-bit linear RGB).
 * Opens natively in Adobe Lightroom, Camera Raw, Darktable, RawTherapee, and Windows Raw Viewer.
 */
public final class DngRawWriter {
    private static final int ROWS_PER_STRIP = 64;

    private static final class Tag {
        final int id;
        final int type;   // 1=BYTE, 2=ASCII, 3=SHORT, 4=LONG, 5=RATIONAL, 10=SRATIONAL
        final int count;
        final byte[] data;

        Tag(int id, int type, int count, byte[] data) {
            this.id = id;
            this.type = type;
            this.count = count;
            this.data = data;
        }
    }

    private DngRawWriter() {}

    /**
     * Converts bottom-up 8-bit sRGB bytes (OpenGL glReadPixels layout) into top-down 16-bit LinearRaw DNG.
     */
    public static void writeFromBottomUpSrgb(Path path, int width, int height, byte[] srgbBottomUp) throws IOException {
        short[] linearRgb = new short[width * height * 3];
        // Precompute accurate IEC 61966-2-1 sRGB -> 16-bit linear LUT
        short[] lut = new short[256];
        for (int i = 0; i < 256; i++) {
            double s = i / 255.0;
            double lin = (s <= 0.04045) ? (s / 12.92) : Math.pow((s + 0.055) / 1.055, 2.4);
            lut[i] = (short) Math.max(0, Math.min(65535, Math.round(lin * 65535.0)));
        }
        for (int y = 0; y < height; y++) {
            int srcRow = (height - 1 - y) * width * 3;
            int dstRow = y * width * 3;
            for (int x = 0; x < width * 3; x++) {
                linearRgb[dstRow + x] = lut[srgbBottomUp[srcRow + x] & 0xFF];
            }
        }
        writeLinear16Dng(path, width, height, linearRgb);
    }

    /**
     * Writes true >8-bit linear-light accumulated multi-frame floats (bottom-up layout) directly into 16-bit LinearRaw DNG!
     */
    public static void writeFromBottomUpLinearFloats(Path path, int width, int height,
                                                     float[] linR, float[] linG, float[] linB, float scale) throws IOException {
        short[] linearRgb = new short[width * height * 3];
        for (int y = 0; y < height; y++) {
            int srcRow = (height - 1 - y) * width;
            int dstRow = y * width * 3;
            for (int x = 0; x < width; x++) {
                int si = srcRow + x;
                int di = dstRow + x * 3;
                linearRgb[di]     = toU16(linR[si] * scale);
                linearRgb[di + 1] = toU16(linG[si] * scale);
                linearRgb[di + 2] = toU16(linB[si] * scale);
            }
        }
        writeLinear16Dng(path, width, height, linearRgb);
    }

    private static short toU16(float v) {
        int q = Math.round(Math.max(0.0f, Math.min(1.0f, v)) * 65535.0f);
        return (short) q;
    }

    private static void writeLinear16Dng(Path path, int width, int height, short[] topDownLinearRgb) throws IOException {
        int bytesPerRow = width * 3 * 2;
        int strips = (height + ROWS_PER_STRIP - 1) / ROWS_PER_STRIP;
        int[] stripOffsets = new int[strips];
        int[] stripCounts = new int[strips];
        for (int i = 0; i < strips; i++) {
            int rows = Math.min(ROWS_PER_STRIP, height - i * ROWS_PER_STRIP);
            stripCounts[i] = rows * bytesPerRow;
        }

        List<Tag> tags = new ArrayList<>();
        tags.add(tagLongs(254, 0));                           // NewSubfileType: full-res
        tags.add(tagLongs(256, width));                       // ImageWidth
        tags.add(tagLongs(257, height));                      // ImageLength
        tags.add(tagShorts(258, 16, 16, 16));                 // BitsPerSample
        tags.add(tagShorts(259, 1));                          // Compression: Uncompressed
        tags.add(tagShorts(262, 34892));                      // PhotometricInterpretation: LinearRaw
        tags.add(tagAscii(271, "CnCamera"));                  // Make
        tags.add(tagAscii(272, "CIEN R1 Mirrorless"));          // Model
        Tag stripOffsetsTag = tagLongs(273, stripOffsets);    // StripOffsets (patched below)
        tags.add(stripOffsetsTag);
        tags.add(tagShorts(274, 1));                          // Orientation: Top-Left
        tags.add(tagShorts(277, 3));                          // SamplesPerPixel: RGB
        tags.add(tagLongs(278, ROWS_PER_STRIP));              // RowsPerStrip
        tags.add(tagLongs(279, stripCounts));                 // StripByteCounts
        tags.add(tagShorts(284, 1));                          // PlanarConfiguration: Chunky
        tags.add(tagAscii(305, "mc-cn-camera 1.0"));          // Software
        tags.add(tagShorts(339, 1, 1, 1));                    // SampleFormat: Unsigned Int
        tags.add(tagBytes(50706, 1, 4, 0, 0));                // DNGVersion 1.4.0.0
        tags.add(tagBytes(50707, 1, 1, 0, 0));                // DNGBackwardVersion 1.1.0.0
        tags.add(tagAscii(50708, "CIEN R1 Full Frame")); // UniqueCameraModel
        tags.add(tagShorts(50714, 0, 0, 0));                  // BlackLevel
        tags.add(tagLongs(50717, 65535, 65535, 65535));       // WhiteLevel
        // Standard XYZ D65 -> Linear sRGB ColorMatrix1 (scaled by 100000)
        tags.add(tagSRationals(50721,
                324045, 100000, -153714, 100000, -49853, 100000,
                -96927, 100000,  187601, 100000,   4156, 100000,
                  5564, 100000,  -20403, 100000, 105723, 100000));
        tags.add(tagRationals(50728, 1, 1, 1, 1, 1, 1));      // AsShotNeutral (D65 neutral)
        tags.add(tagShorts(50778, 21));                       // CalibrationIlluminant1: D65
        tags.add(tagLongs(50829, 0, 0, height, width));       // ActiveArea (top, left, bottom, right)

        tags.sort(Comparator.comparingInt(t -> t.id));

        int headerAndIfdSize = 8 + 2 + tags.size() * 12 + 4;
        int extraDataOffset = headerAndIfdSize;
        int extraDataSize = 0;
        for (Tag t : tags) {
            if (t.data.length > 4) {
                extraDataSize += (t.data.length + 1) & ~1; // 2-byte word align
            }
        }
        int pixelStart = (extraDataOffset + extraDataSize + 3) & ~3;
        int curStripOffset = pixelStart;
        for (int i = 0; i < strips; i++) {
            stripOffsets[i] = curStripOffset;
            curStripOffset += stripCounts[i];
        }
        // Rewrite StripOffsets tag bytes with finalized offsets
        ByteBuffer offBuf = ByteBuffer.wrap(stripOffsetsTag.data).order(ByteOrder.LITTLE_ENDIAN);
        for (int off : stripOffsets) offBuf.putInt(off);

        Files.createDirectories(path.getParent());
        try (OutputStream os = new BufferedOutputStream(Files.newOutputStream(path), 65536)) {
            ByteBuffer hdr = ByteBuffer.allocate(8 + 2 + tags.size() * 12 + 4).order(ByteOrder.LITTLE_ENDIAN);
            // Little-endian TIFF header
            hdr.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
            hdr.putShort((short) tags.size());

            int curExtra = extraDataOffset;
            for (Tag t : tags) {
                hdr.putShort((short) t.id);
                hdr.putShort((short) t.type);
                hdr.putInt(t.count);
                if (t.data.length <= 4) {
                    hdr.put(t.data);
                    for (int p = t.data.length; p < 4; p++) hdr.put((byte) 0);
                } else {
                    hdr.putInt(curExtra);
                    curExtra += (t.data.length + 1) & ~1;
                }
            }
            hdr.putInt(0); // Next IFD = 0
            os.write(hdr.array());

            int written = headerAndIfdSize;
            for (Tag t : tags) {
                if (t.data.length > 4) {
                    os.write(t.data);
                    written += t.data.length;
                    if ((t.data.length & 1) != 0) {
                        os.write(0);
                        written++;
                    }
                }
            }
            while (written < pixelStart) {
                os.write(0);
                written++;
            }

            // Stream 16-bit little-endian pixel rows cleanly
            byte[] rowBuf = new byte[bytesPerRow];
            for (int y = 0; y < height; y++) {
                int base = y * width * 3;
                int bi = 0;
                for (int i = 0; i < width * 3; i++) {
                    int v = topDownLinearRgb[base + i] & 0xFFFF;
                    rowBuf[bi++] = (byte) (v & 0xFF);
                    rowBuf[bi++] = (byte) ((v >>> 8) & 0xFF);
                }
                os.write(rowBuf);
            }
        }
    }

    private static Tag tagBytes(int id, int... vals) {
        byte[] d = new byte[vals.length];
        for (int i = 0; i < vals.length; i++) d[i] = (byte) vals[i];
        return new Tag(id, 1, vals.length, d);
    }

    private static Tag tagAscii(int id, String s) {
        byte[] raw = s.getBytes(StandardCharsets.US_ASCII);
        byte[] d = new byte[raw.length + 1];
        System.arraycopy(raw, 0, d, 0, raw.length);
        return new Tag(id, 2, d.length, d);
    }

    private static Tag tagShorts(int id, int... vals) {
        ByteBuffer b = ByteBuffer.allocate(vals.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int v : vals) b.putShort((short) v);
        return new Tag(id, 3, vals.length, b.array());
    }

    private static Tag tagLongs(int id, int... vals) {
        ByteBuffer b = ByteBuffer.allocate(vals.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int v : vals) b.putInt(v);
        return new Tag(id, 4, vals.length, b.array());
    }

    private static Tag tagRationals(int id, int... numDenPairs) {
        int count = numDenPairs.length / 2;
        ByteBuffer b = ByteBuffer.allocate(count * 8).order(ByteOrder.LITTLE_ENDIAN);
        for (int v : numDenPairs) b.putInt(v);
        return new Tag(id, 5, count, b.array());
    }

    private static Tag tagSRationals(int id, int... numDenPairs) {
        int count = numDenPairs.length / 2;
        ByteBuffer b = ByteBuffer.allocate(count * 8).order(ByteOrder.LITTLE_ENDIAN);
        for (int v : numDenPairs) b.putInt(v);
        return new Tag(id, 10, count, b.array());
    }
}
