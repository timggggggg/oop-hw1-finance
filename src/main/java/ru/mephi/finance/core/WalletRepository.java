package ru.mephi.finance.core;

import java.io.IOException;
import java.util.Map;

public interface WalletRepository {
    Map<String, WalletSnapshot> load() throws IOException;

    /** Replaces the saved state as a unit, including both wallets affected by a transfer. */
    void save(Map<String, WalletSnapshot> wallets) throws IOException;
}
