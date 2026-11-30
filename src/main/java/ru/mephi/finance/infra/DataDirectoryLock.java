package ru.mephi.finance.infra;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class DataDirectoryLock implements Closeable {
    private final FileChannel channel;

    private DataDirectoryLock(FileChannel channel) {
        this.channel = channel;
    }

    public static DataDirectoryLock open(Path directory) throws IOException {
        Files.createDirectories(directory);
        Path lockFile = directory.resolve(FinanceFiles.LOCK_FILE);
        FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (channel.tryLock() != null) {
                return new DataDirectoryLock(channel);
            }
            throw new IOException("Каталог данных уже используется другим экземпляром приложения.");
        } catch (OverlappingFileLockException overlap) {
            IOException failure = new IOException("Каталог данных уже используется другим экземпляром приложения.", overlap);
            closeAfterFailure(channel, failure);
            throw failure;
        } catch (IOException | RuntimeException failure) {
            closeAfterFailure(channel, failure);
            throw failure;
        }
    }

    private static void closeAfterFailure(FileChannel channel, Throwable failure) {
        try {
            channel.close();
        } catch (IOException closeFailure) {
            failure.addSuppressed(closeFailure);
        }
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
