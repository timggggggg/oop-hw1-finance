package ru.mephi.finance.infra;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.mephi.finance.core.Credential;
import ru.mephi.finance.core.Kind;
import ru.mephi.finance.core.Transaction;
import ru.mephi.finance.core.WalletSnapshot;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinanceFilesTest {
    private static final LocalDate DATE = LocalDate.of(2026, 2, 28);
    private static final String SNAPSHOT_HEADER = "record_v1,name,kind,amount,date,note\n";
    private static final Credential CREDENTIAL = new Credential(
            Base64.getEncoder().encodeToString(new byte[16]),
            Base64.getEncoder().encodeToString(new byte[32]));

    @TempDir
    Path directory;

    @Test
    void missingFilesRepresentEmptyStorage() throws IOException {
        assertEquals(Map.of(), new FileWalletRepository(directory.resolve("новый")).load());
        assertEquals(Optional.empty(), new FileAccountRepository(directory).find("alice"));
    }

    @Test
    void registeredAccountsAreReadByFreshRepository() throws IOException {
        Path data = directory.resolve("данные");
        var accounts = new FileAccountRepository(data);
        accounts.create("alice", CREDENTIAL);
        accounts.create("bob", CREDENTIAL);

        var reopened = new FileAccountRepository(data);
        assertEquals(Optional.of(CREDENTIAL), reopened.find("alice"));
        assertEquals(Optional.of(CREDENTIAL), reopened.find("bob"));
        assertEquals(Optional.empty(), reopened.find("charlie"));
        assertThrows(IllegalArgumentException.class, () -> reopened.create("alice", CREDENTIAL));
    }

    @Test
    void malformedAccountFileCannotBeSilentlyOverwritten() throws IOException {
        String invalid = "accounts_v1,login,salt,hash\naccount,alice,invalid,invalid\n";
        Path path = Files.writeString(directory.resolve("accounts.csv"), invalid);
        var accounts = new FileAccountRepository(directory);

        assertThrows(IOException.class, () -> accounts.find("alice"));
        assertThrows(IOException.class, () -> accounts.create("bob", CREDENTIAL));
        assertEquals(invalid, Files.readString(path));
    }

    @Test
    void balancesAndTransferLegsRoundTripInIndependentWallets() throws IOException {
        String category = "Переводы";
        var sent = new Transaction(Kind.EXPENSE, category, new BigDecimal("12.30"), DATE, "Получатель: bob");
        var received = new Transaction(Kind.INCOME, category, new BigDecimal("12.30"), DATE, "Отправитель: alice");
        var alice = new WalletSnapshot(List.of(category), Map.of(category, new BigDecimal("20.00")), List.of(sent));
        var bob = new WalletSnapshot(List.of(category), Map.of(), List.of(received));
        var original = Map.of("alice", alice, "bob", bob, "charlie", WalletSnapshot.empty());

        new FileWalletRepository(directory).save(original);

        assertEquals(original, new FileWalletRepository(directory).load());
    }

    @Test
    void csvSnapshotRoundTripsUnicodeCommasQuotesAndEmptyFields() throws IOException {
        String category = "Кафе, «Бистро»";
        var transaction = new Transaction(Kind.EXPENSE, category, new BigDecimal("123.45"), DATE, "Чек \"А,7\"");
        var income = new Transaction(Kind.INCOME, "Бонус", new BigDecimal("174.75"), DATE, "");
        var wallet = new WalletSnapshot(List.of(category, "Бонус"), Map.of(category, new BigDecimal("350.00")),
                List.of(transaction, income));
        Path path = directory.resolve("снимок.csv");

        WalletCsv.exportSnapshot(path, wallet);

        assertEquals(wallet, WalletCsv.importSnapshot(path));
        assertTrue(Files.readString(path).contains("\"Чек \"\"А,7\"\"\""));
    }

    @Test
    void privateDatabaseCannotBeReadAsPortableSnapshot() throws IOException {
        new FileWalletRepository(directory).save(Map.of("alice", WalletSnapshot.empty()));

        assertThrows(IOException.class, () -> WalletCsv.importSnapshot(directory.resolve("wallets.csv")));
    }

    @Test
    void importRejectsAnOperationReferencingAnUnknownCategory() throws IOException {
        Path path = Files.writeString(directory.resolve("invalid.csv"),
                SNAPSHOT_HEADER + "operation,Неизвестная,EXPENSE,12.34,2026-02-28,\n");

        assertTrue(assertThrows(IOException.class, () -> WalletCsv.importSnapshot(path))
                .getMessage().contains("не найдена"));
    }

    @Test
    void importRejectsDuplicateBudgetAndInvalidDate() throws IOException {
        Path path = Files.writeString(directory.resolve("invalid.csv"),
                SNAPSHOT_HEADER + "category,Еда,,,,\nbudget,Еда,,12,,\nbudget,Еда,,30,,\n");

        assertThrows(IOException.class, () -> WalletCsv.importSnapshot(path));

        Files.writeString(path, SNAPSHOT_HEADER + "category,Еда,,,,\noperation,Еда,EXPENSE,5,2026-02-29,\n");

        assertThrows(IOException.class, () -> WalletCsv.importSnapshot(path));
    }

    @Test
    void importRejectsUnclosedCsvQuotes() throws IOException {
        Path path = Files.writeString(directory.resolve("invalid.csv"),
                SNAPSHOT_HEADER + "category,\"Незакрытая категория,,,,\n");

        assertTrue(assertThrows(IOException.class, () -> WalletCsv.importSnapshot(path))
                .getMessage().contains("не закрыто"));
    }

    @Test
    void importedDatesStayWithinCliDateRange() throws IOException {
        Path path = directory.resolve("invalid.csv");
        for (String date : List.of("0000-01-01", "+10000-01-01")) {
            Files.writeString(path, SNAPSHOT_HEADER + "category,Еда,,,,\noperation,Еда,EXPENSE,5," + date + ",\n");
            assertTrue(assertThrows(IOException.class, () -> WalletCsv.importSnapshot(path))
                    .getMessage().contains("0001–9999"));
        }
    }

    @Test
    void failedReplacementPreservesFileAndRemovesTemporaryFile() throws IOException {
        Path report = Files.writeString(directory.resolve("report.txt"), "Успешная запись");

        assertThrows(IOException.class, () -> FinanceFiles.writeAtomic(report, "Непарный суррогат \uD800"));

        assertEquals("Успешная запись", Files.readString(report));
        try (var files = Files.list(directory)) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void reportWritesUtf8AndRejectsReservedDestinationsThroughParentTraversal() throws IOException {
        Path data = Files.createDirectory(directory.resolve("data"));
        Path nested = Files.createDirectory(data.resolve("nested"));
        Path report = directory.resolve("report.txt");

        FinanceFiles.writeReport(report, data, "Общий доход: 40.50");

        assertEquals("Общий доход: 40.50", Files.readString(report));
        assertThrows(IOException.class,
                () -> FinanceFiles.checkExportPath(nested.resolve("../accounts.csv"), data));
        assertThrows(IOException.class, () -> FinanceFiles.checkExportPath(data.resolve("wallets.csv"), data));
        assertThrows(IOException.class, () -> FinanceFiles.writeReport(data.resolve("finance.lock"), data, "Лишнее"));
        assertFalse(Files.exists(data.resolve("finance.lock")));
    }

    @Test
    void onlyOneInstanceCanHoldTheSameDataDirectoryLock() throws IOException {
        var first = DataDirectoryLock.open(directory);
        try (first) {
            assertThrows(IOException.class, () -> DataDirectoryLock.open(directory));
        }

        DataDirectoryLock.open(directory).close();
    }
}
