package com.company.ops.attachment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Content-addressed local blob store.
 *
 * <p>Files are stored once per SHA-256 under {@code blobs/xx/yy/<hash>}. The
 * attachment row keeps a per-record {@code storage_key} (logical) and the
 * content hash used to resolve the blob, so the database's unique constraint on
 * storage_key never collides when the same file is attached to two objects.</p>
 */
@Component
public class AttachmentStorage {

    private static final System.Logger LOG = System.getLogger(AttachmentStorage.class.getName());

    private final Path root;

    public AttachmentStorage(@Value("${ops.attachment.root:./data/attachments}") String root) {
        this.root = Paths.get(root).toAbsolutePath().normalize();
    }

    public StoredBlob store(InputStream input, String originalName) {
        Path temp = null;
        try {
            Path tempDir = root.resolve("tmp");
            Files.createDirectories(tempDir);
            temp = Files.createTempFile(tempDir, "upload-", ".tmp");

            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream stream = new DigestInputStream(input, digest)) {
                Files.copy(stream, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            long size = Files.size(temp);
            String hash = HexFormat.of().formatHex(digest.digest());
            Path target = blobPath(hash);
            if (Files.exists(target)) {
                Files.deleteIfExists(temp);
            } else {
                Files.createDirectories(target.getParent());
                move(temp, target);
            }
            return new StoredBlob(hash, size, target);
        } catch (IOException ex) {
            deleteQuietly(temp);
            throw new UncheckedIOException("cannot store attachment " + originalName, ex);
        } catch (NoSuchAlgorithmException ex) {
            deleteQuietly(temp);
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public Path resolve(String contentHash) {
        if (contentHash == null || !contentHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("invalid content hash");
        }
        return blobPath(contentHash);
    }

    private Path blobPath(String hash) {
        return root.resolve("blobs").resolve(hash.substring(0, 2))
                .resolve(hash.substring(2, 4)).resolve(hash);
    }

    private void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            LOG.log(System.Logger.Level.WARNING, "cannot remove temp upload " + path, ex);
        }
    }

    public record StoredBlob(String contentHash, long sizeBytes, Path path) {
    }
}
