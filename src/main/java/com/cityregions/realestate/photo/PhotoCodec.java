package com.cityregions.realestate.photo;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Decodes whatever a client sends and writes it again as a small JPEG, so that the server only ever stores
 * images that it produced itself and that fit the size limits.
 */
public final class PhotoCodec {
    public static final int MAX_INPUT_BYTES = 480_000;
    public static final int MAX_STORED_BYTES = 150_000;
    public static final int MAX_SIDE = 640;
    public static final int MAX_SOURCE_SIDE = 8_192;

    private PhotoCodec() {
    }

    /** Re-encodes the image to fit {@code maxSide}; throws when it is not a valid, reasonably sized image. */
    public static byte[] reencode(byte[] data, int maxSide) throws IOException {
        return reencode(data, maxSide, MAX_INPUT_BYTES);
    }

    /** The client reads full-size screenshots, so it allows far larger input than the server does. */
    public static byte[] reencode(byte[] data, int maxSide, int maxInputBytes) throws IOException {
        System.setProperty("java.awt.headless", "true");
        if (data.length == 0 || data.length > maxInputBytes) {
            throw new IOException("Bad image size");
        }
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(data));
        if (source == null || source.getWidth() < 16 || source.getHeight() < 16
                || source.getWidth() > MAX_SOURCE_SIDE || source.getHeight() > MAX_SOURCE_SIDE) {
            throw new IOException("Not an image or wrong dimensions");
        }
        double scale = Math.min(1.0, (double) maxSide / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage rgb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        byte[] result = writeJpeg(rgb, 0.85f);
        if (result.length > MAX_STORED_BYTES) {
            result = writeJpeg(rgb, 0.6f);
        }
        if (result.length > MAX_STORED_BYTES) {
            throw new IOException("Image is too large after compression");
        }
        return result;
    }

    private static byte[] writeJpeg(BufferedImage image, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try {
            ImageWriteParam params = writer.getDefaultWriteParam();
            params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            params.setCompressionQuality(quality);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
                writer.setOutput(stream);
                writer.write(null, new IIOImage(image, null, null), params);
            }
            return out.toByteArray();
        } finally {
            writer.dispose();
        }
    }
}
