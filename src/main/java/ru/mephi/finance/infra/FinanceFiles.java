package ru.mephi.finance.infra;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;

public final class FinanceFiles {
    static final String ACCOUNTS_FILE = "accounts.csv";
    static final String WALLETS_FILE = "wallets.csv";
    static final String LOCK_FILE = "finance.lock";
    private static final List<String> PRIVATE_FILES = List.of(ACCOUNTS_FILE, WALLETS_FILE, LOCK_FILE);

    private FinanceFiles() {
    }

    public static void checkExportPath(Path destination, Path dataDirectory) throws IOException {
        Path absolute = destination.toAbsolutePath();
        Path parent = absolute.getParent();
        if (parent == null || absolute.getFileName() == null) {
            throw new IOException("Укажите имя выходного файла.");
        }
        Path realParent = parent.toRealPath();
        Path realDestination = realParent.resolve(absolute.getFileName());
        Path realDataDirectory = dataDirectory.toRealPath();
        Path windowsAlias = realDestination;
        if (realDestination.getFileSystem().getSeparator().equals("\\")) {
            String name = realDestination.getFileName().toString().replaceFirst("[ .]+$", "");
            windowsAlias = realParent.resolve(name);
        }
        for (String name : PRIVATE_FILES) {
            Path privateFile = realDataDirectory.resolve(name);
            if (windowsAlias.equals(privateFile)
                    || (Files.exists(realDestination) && Files.exists(privateFile)
                    && Files.isSameFile(realDestination, privateFile))) {
                throw new IOException("Выходной файл совпадает со служебным файлом приложения.");
            }
        }
    }

    public static void writeReport(Path destination, Path dataDirectory, String report) throws IOException {
        checkExportPath(destination, dataDirectory);
        writeAtomic(destination, report);
    }

    static void writeAtomic(Path destination, String content) throws IOException {
        Path absolute = destination.toAbsolutePath();
        Path temporary = Files.createTempFile(absolute.getParent(), ".finance-", ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temporary, absolute, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }
}
