package io.github.mnaputra.craftron.browser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * A directory for Chromium's cache and cookies that belongs to this game alone. Chromium allows one process per
 * directory: a second one reports success but never opens a page. Two games started from the same game directory
 * therefore need separate ones.
 *
 * <p>The claim ends with {@link #close()} or with the process, also when it crashes. Keep the instance reachable for as
 * long as Chromium runs, because an unreachable file channel is closed and gives the directory up.</p>
 */
public final class ProfileDirectory implements Closeable {
    static final String LOCK_FILE = "craftron.lock";
    static final int MAX_DIRECTORIES = 16;
    private static final Logger LOGGER = LoggerFactory.getLogger("Craftron/JCEF");

    private final Path path;
    /** {@code null} if the file system does not support locks. */
    private final FileChannel channel;

    private ProfileDirectory(Path path, FileChannel channel) {
        this.path = path;
        this.channel = channel;
    }

    /**
     * Claims {@code preferred}, or the first free one of {@code preferred-2}, {@code preferred-3}, ... while other games
     * use it. Freed directories are used again, so their cookies survive.
     *
     * @throws IOException if a directory cannot be created or all of them are in use
     */
    public static ProfileDirectory claim(Path preferred) throws IOException {
        for (int number = 1; number <= MAX_DIRECTORIES; number++) {
            Path candidate = number == 1 ? preferred : preferred.resolveSibling(preferred.getFileName() + "-" + number);
            Files.createDirectories(candidate);
            FileChannel channel = null;
            try {
                channel = FileChannel.open(
                        candidate.resolve(LOCK_FILE), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                FileLock lock = channel.tryLock();
                if (lock != null) {
                    return new ProfileDirectory(candidate, channel);
                }
            } catch (OverlappingFileLockException e) {
                // Claimed by this very process
            } catch (IOException e) {
                LOGGER.warn("Cannot lock {}; a second game using the same directory will not show pages", candidate, e);
                closeQuietly(channel);
                return new ProfileDirectory(candidate, null);
            }
            closeQuietly(channel);
        }
        throw new IOException("All " + MAX_DIRECTORIES + " browser profiles are in use by other games");
    }

    public Path path() {
        return path;
    }

    @Override
    public void close() throws IOException {
        if (channel != null) {
            channel.close();
        }
    }

    private static void closeQuietly(FileChannel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException ignored) {
                // Nothing was written
            }
        }
    }
}
