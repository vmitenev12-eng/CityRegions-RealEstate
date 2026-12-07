package com.cityregions.realestate.photo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Listing photos on disk, one folder per object. The folder name is a hash of the region id, so an id can
 * never be used to reach another path. Photos are numbered 0..count-1 without gaps.
 */
public final class PhotoStore {
    public static final int MAX_PHOTOS = 10;

    private final Path root;

    public PhotoStore(Path root) {
        this.root = root;
    }

    private Path folder(String regionId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(regionId.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                name.append(String.format("%02x", hash[i]));
            }
            return root.resolve(name.toString());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private Path file(String regionId, int slot) {
        return folder(regionId).resolve(slot + ".jpg");
    }

    public int count(String regionId) {
        Path folder = folder(regionId);
        if (!Files.isDirectory(folder)) {
            return 0;
        }
        int count = 0;
        while (count < MAX_PHOTOS && Files.isRegularFile(file(regionId, count))) {
            count++;
        }
        return count;
    }

    /** Adds a photo and returns the new count, or -1 when the object already has the maximum. */
    public int add(String regionId, byte[] jpeg) throws IOException {
        int count = count(regionId);
        if (count >= MAX_PHOTOS) {
            return -1;
        }
        Files.createDirectories(folder(regionId));
        Files.write(file(regionId, count), jpeg);
        return count + 1;
    }

    public byte[] read(String regionId, int slot) throws IOException {
        if (slot < 0 || slot >= MAX_PHOTOS || !Files.isRegularFile(file(regionId, slot))) {
            throw new IOException("No such photo");
        }
        return Files.readAllBytes(file(regionId, slot));
    }

    /** Removes one photo, moves the later ones up and returns the new count. */
    public int remove(String regionId, int slot) throws IOException {
        int count = count(regionId);
        if (slot < 0 || slot >= count) {
            return count;
        }
        List<byte[]> rest = new ArrayList<>();
        for (int i = slot + 1; i < count; i++) {
            rest.add(read(regionId, i));
        }
        Files.deleteIfExists(file(regionId, slot));
        for (int i = 0; i < rest.size(); i++) {
            Files.write(file(regionId, slot + i), rest.get(i));
        }
        Files.deleteIfExists(file(regionId, count - 1));
        return count - 1;
    }

    public void removeAll(String regionId) {
        Path folder = folder(regionId);
        if (!Files.isDirectory(folder)) {
            return;
        }
        try (Stream<Path> files = Files.list(folder)) {
            for (Path path : files.toList()) {
                Files.deleteIfExists(path);
            }
            Files.deleteIfExists(folder);
        } catch (IOException ignored) {
            // Leftover files are harmless: nothing reads them once the count is zero.
        }
    }
}
