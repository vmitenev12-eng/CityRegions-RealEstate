package com.cityregions.realestate.photo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class PhotoStoreTest {
    private static byte[] png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, 0xFF000000 | (x * 7 + y * 13) & 0xFFFFFF);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test
    void reencodeShrinksLargeImagesToJpegAndRejectsGarbage() throws IOException {
        byte[] result = PhotoCodec.reencode(png(1280, 720), PhotoCodec.MAX_SIDE, 8_000_000);
        BufferedImage decoded = ImageIO.read(new java.io.ByteArrayInputStream(result));
        assertEquals(PhotoCodec.MAX_SIDE, decoded.getWidth());
        assertEquals(360, decoded.getHeight());
        assertTrue(result.length <= PhotoCodec.MAX_STORED_BYTES);
        assertThrows(IOException.class, () -> PhotoCodec.reencode(new byte[]{1, 2, 3, 4}, PhotoCodec.MAX_SIDE));
        assertThrows(IOException.class, () -> PhotoCodec.reencode(png(8, 8), PhotoCodec.MAX_SIDE));
        assertThrows(IOException.class, () -> PhotoCodec.reencode(new byte[PhotoCodec.MAX_INPUT_BYTES + 1], PhotoCodec.MAX_SIDE));
    }

    @Test
    void storeKeepsNumbersContiguousLimitsCountAndIgnoresPathTricks() throws IOException {
        Path root = Files.createTempDirectory("photos");
        PhotoStore store = new PhotoStore(root);
        String id = "../../etc/city-h1";
        for (int i = 0; i < PhotoStore.MAX_PHOTOS; i++) {
            assertEquals(i + 1, store.add(id, new byte[]{(byte) i}));
        }
        assertEquals(-1, store.add(id, new byte[]{99}));
        assertEquals(PhotoStore.MAX_PHOTOS - 1, store.remove(id, 2));
        assertArrayEquals(new byte[]{3}, store.read(id, 2));
        assertEquals(PhotoStore.MAX_PHOTOS - 1, store.count(id));
        try (var files = Files.list(root)) {
            assertEquals(1, files.count());
        }
        store.removeAll(id);
        assertEquals(0, store.count(id));
        assertThrows(IOException.class, () -> store.read(id, 0));
    }
}
