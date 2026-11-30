package ru.mephi.finance.infra;

import ru.mephi.finance.core.WalletRepository;
import ru.mephi.finance.core.WalletSnapshot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

public final class FileWalletRepository implements WalletRepository {
    private final Path path;

    public FileWalletRepository(Path directory) {
        path = directory.toAbsolutePath().resolve(FinanceFiles.WALLETS_FILE);
    }

    @Override
    public Map<String, WalletSnapshot> load() throws IOException {
        return Files.notExists(path) ? Map.of() : WalletCsv.loadWallets(path);
    }

    @Override
    public void save(Map<String, WalletSnapshot> wallets) throws IOException {
        Files.createDirectories(path.getParent());
        WalletCsv.saveWallets(path, wallets);
    }
}
