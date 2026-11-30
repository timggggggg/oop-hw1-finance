package ru.mephi.finance.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FinanceServiceTest {
    private static final String PASSWORD = "конь 123";
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC);
    private static Credential testCredential;

    private final MemoryAccounts accounts = new MemoryAccounts();
    private final MemoryWallets wallets = new MemoryWallets();
    private final FinanceService service = new FinanceService(accounts, wallets, CLOCK);

    @BeforeAll
    static void prepareCredential() {
        testCredential = Passwords.create(PASSWORD);
    }

    @BeforeEach
    void populateAccounts() {
        accounts.credentials.put("alice", testCredential);
        accounts.credentials.put("bob", testCredential);
    }

    @Test
    void registersAndAuthenticatesNormalizedLoginsWithSaltedPasswords() throws IOException {
        service.register("New.User", PASSWORD);
        service.register("Another", PASSWORD);
        Credential first = accounts.credentials.get("new.user");
        Credential second = accounts.credentials.get("another");
        assertNotEquals(first.salt(), second.salt());
        assertNotEquals(first.hash(), second.hash());
        assertNotEquals(PASSWORD, first.hash());
        assertThrows(FinanceException.class, () -> service.register("new.USER", PASSWORD));

        service.login("NEW.user", PASSWORD);
        assertEquals("new.user", service.currentLogin());
        assertEquals(WalletSnapshot.empty(), service.snapshot());
    }

    @Test
    void rejectsInvalidCredentialsAndProtectsTheWallet() {
        assertThrows(FinanceException.class, () -> service.register("wrong/login", PASSWORD));
        assertThrows(FinanceException.class, () -> service.register("valid-login", "      "));
        assertThrows(FinanceException.class, () -> service.login("alice", PASSWORD + "x"));
        assertThrows(FinanceException.class, () -> service.login("other", PASSWORD));
        assertNull(service.currentLogin());
        assertEquals(0, wallets.loadCount);
        assertThrows(FinanceException.class, () -> service.createCategory("Скрытая"));
        assertThrows(FinanceException.class, service::snapshot);
    }

    @Test
    void recordsExactMoneyAndDefaultOperationDate() throws IOException {
        loginAlice();
        service.createCategory("Зарплата");
        service.createCategory("Еда");
        service.add(Kind.INCOME, "зарплата", money("0.10"), null, "Первая выплата");
        service.add(Kind.INCOME, "Зарплата", money("0.20"), null, "Вторая выплата");
        service.add(Kind.EXPENSE, "еда", money("0.01"), TODAY.minusDays(1), null);

        Report report = all();
        assertEquals(money("0.30"), report.income());
        assertEquals(money("0.01"), report.expense());
        assertEquals(money("0.29"), report.balance());
        assertEquals(3, report.operationCount());
        assertEquals(TODAY, service.history().get(0).date());
        assertEquals("Первая выплата", service.history().get(0).note());
        assertEquals(TODAY.minusDays(1), service.history().get(2).date());
    }

    @Test
    void rejectsInvalidMoneyAndNoteWithoutAddingAnOperation() throws IOException {
        loginAlice();
        service.createCategory("Еда");

        for (String amount : List.of("0", "-1", "0.001", "1000000000000000000")) {
            assertThrows(FinanceException.class,
                    () -> service.add(Kind.EXPENSE, "Еда", money(amount), null, ""));
        }
        assertThrows(FinanceException.class, () -> service.add(Kind.EXPENSE, "Еда", money("5"), null, "\u001B[2J"));
        assertThrows(FinanceException.class, () -> service.setBudget("Еда", money("-1")));
        assertTrue(service.history().isEmpty());
        assertTrue(service.snapshot().budgets().isEmpty());
    }

    @Test
    void renamingCategoryKeepsBudgetAndHistoricalOperations() throws IOException {
        loginAlice();
        service.createCategory("Еда");
        service.setBudget("еда", money("200"));
        service.add(Kind.EXPENSE, "ЕДА", money("75"), null, "Обед");
        service.renameCategory("Еда", "ЕДА");
        assertEquals("ЕДА", service.history().get(0).category());
        service.renameCategory("еда", "Продукты");
        service.setBudget("продукты", money("210"));

        assertEquals(List.of("Продукты"), service.snapshot().categories());
        assertEquals(Map.of("Продукты", money("210.00")), service.snapshot().budgets());
        assertEquals("Продукты", service.history().get(0).category());
        CategorySummary summary = all().categories().get(0);
        assertEquals(money("75.00"), summary.expense());
        assertEquals(money("135.00"), summary.remaining());
    }

    @Test
    void protectsUsedCategoriesAndRejectsCaseInsensitiveDuplicates() throws IOException {
        loginAlice();
        service.createCategory("Еда");
        service.createCategory("Транспорт");
        service.setBudget("Транспорт", money("100"));
        service.add(Kind.EXPENSE, "Еда", money("10"), null, "");

        assertThrows(FinanceException.class, () -> service.createCategory(" еда "));
        assertThrows(FinanceException.class, () -> service.renameCategory("Еда", "транспорт"));
        assertThrows(FinanceException.class, () -> service.deleteCategory("Еда"));
        assertThrows(FinanceException.class, () -> service.deleteCategory("Транспорт"));
        service.clearBudget("транспорт");
        service.deleteCategory("транспорт");
        assertEquals(List.of("Еда"), service.snapshot().categories());
    }

    @Test
    void combinesCategoryAndInclusiveDateFiltersWithoutDuplicatingCounts() throws IOException {
        loginAlice();
        service.createCategory("Еда");
        service.createCategory("Такси");
        service.createCategory("Зарплата");
        service.setBudget("Еда", money("100"));
        service.add(Kind.EXPENSE, "Еда", money("12"), TODAY.minusDays(2), "");
        service.add(Kind.EXPENSE, "Еда", money("10"), TODAY.minusDays(1), "");
        service.add(Kind.EXPENSE, "Такси", money("5"), TODAY, "");
        service.add(Kind.INCOME, "Зарплата", money("25"), TODAY, "");
        service.add(Kind.EXPENSE, "Еда", money("3"), TODAY.plusDays(1), "");

        Report report = service.report(List.of("еда", "Такси", "ЕДА"), TODAY.minusDays(1), TODAY);
        assertEquals(2, report.operationCount());
        assertEquals(money("0.00"), report.income());
        assertEquals(money("15.00"), report.expense());
        assertEquals(List.of("Еда", "Такси"), report.categories().stream().map(CategorySummary::name).toList());
        assertEquals(money("10.00"), report.categories().get(0).expense());
        assertEquals(money("75.00"), report.categories().get(0).remaining());
        assertNull(report.categories().get(1).remaining());
    }

    @Test
    void separatesEmptyReportsFromUnknownCategoriesAndInvalidDates() throws IOException {
        loginAlice();
        service.createCategory("Подарки");

        Report empty = service.report(List.of("Подарки"), TODAY, null);
        assertEquals(0, empty.operationCount());
        assertEquals(money("0.00"), empty.income());
        assertTrue(assertThrows(FinanceException.class, () -> service.report(List.of("Неизвестная"), null, null))
                .getMessage().contains("Неизвестная"));
        assertThrows(FinanceException.class, () -> service.report(List.of(), TODAY, TODAY.minusDays(1)));
    }

    @Test
    void warnsAtEightyPercentAtTheLimitAndBeyondIt() throws IOException {
        loginAlice();
        service.createCategory("Доход");
        service.createCategory("Еда");
        service.add(Kind.INCOME, "Доход", money("150"), null, "");
        service.setBudget("Еда", money("100"));

        assertTrue(service.add(Kind.EXPENSE, "Еда", money("79.99"), null, "").isEmpty());
        assertTrue(service.add(Kind.EXPENSE, "Еда", money("0.01"), null, "").get(0).contains("80%"));
        assertTrue(service.add(Kind.EXPENSE, "Еда", money("20"), null, "").get(0).contains("исчерпан"));
        assertTrue(service.add(Kind.EXPENSE, "Еда", money("0.50"), null, "").get(0).contains("превышен на 0.50"));
        assertTrue(service.setBudget("Еда", money("0")).get(0).contains("превышен на 100.50"));
    }

    @Test
    void warnsAboutNegativeAndZeroWalletBalances() throws IOException {
        loginAlice();
        service.createCategory("Прочее");
        List<String> negative = service.add(Kind.EXPENSE, "Прочее", money("5"), null, "");
        assertTrue(negative.get(0).contains("Расходы превысили доходы на 5.00"));
        List<String> zero = service.add(Kind.INCOME, "Прочее", money("5"), null, "");
        assertTrue(zero.get(0).contains("Баланс кошелька равен нулю"));
    }

    @Test
    void transfersRecordBothSidesAndAreReloadedWithWalletIsolation() throws IOException {
        loginAlice();
        service.createCategory("Зарплата");
        service.add(Kind.INCOME, "Зарплата", money("100"), null, "");
        service.transfer("BOB", money("25.50"), "За книги");
        assertTrue(wallets.snapshots.isEmpty());
        assertEquals(money("74.50"), all().balance());
        assertEquals(new Transaction(Kind.EXPENSE, "Переводы", money("25.50"), TODAY, "Кому: bob. За книги"),
                service.history().get(1));
        service.logout();
        assertNull(service.currentLogin());

        service.login("Bob", PASSWORD);
        assertEquals(List.of("Переводы"), service.snapshot().categories());
        assertEquals(money("25.50"), all().balance());
        assertEquals(new Transaction(Kind.INCOME, "Переводы", money("25.50"), TODAY, "От кого: alice. За книги"),
                service.history().get(0));
        assertEquals(2, wallets.loadCount);
    }

    @Test
    void invalidTransfersDoNotCreateCategoriesOrChangeEitherWallet() throws IOException {
        loginAlice();
        service.createCategory("Зарплата");
        service.add(Kind.INCOME, "Зарплата", money("10"), null, "");
        WalletSnapshot before = service.snapshot();

        assertThrows(FinanceException.class, () -> service.transfer("ALICE", money("1"), ""));
        assertThrows(FinanceException.class, () -> service.transfer("charlie", money("1"), ""));
        assertThrows(FinanceException.class, () -> service.transfer("bob", money("10.01"), ""));
        assertThrows(FinanceException.class, () -> service.transfer("bob", money("1"), "x".repeat(201)));
        assertEquals(before, service.snapshot());
        service.logout();
        service.login("bob", PASSWORD);
        assertEquals(WalletSnapshot.empty(), service.snapshot());
    }

    @Test
    void failedLogoutLeavesBothTransferSidesAvailableForRetry() throws IOException {
        loginAlice();
        service.createCategory("Доход");
        service.add(Kind.INCOME, "Доход", money("20"), null, "");
        service.transfer("bob", money("20"), "");
        wallets.failSave = true;

        assertThrows(IOException.class, service::logout);
        assertEquals("alice", service.currentLogin());
        assertEquals(money("0.00"), all().balance());
        assertTrue(wallets.snapshots.isEmpty());
        wallets.failSave = false;
        service.logout();
        assertEquals(2, wallets.snapshots.size());
        assertEquals(2, wallets.snapshots.get("alice").transactions().size());
        assertEquals(1, wallets.snapshots.get("bob").transactions().size());
    }

    @Test
    void failedWalletLoadDoesNotStartAnAuthenticatedSession() throws IOException {
        wallets.failLoad = true;
        assertThrows(IOException.class, this::loginAlice);
        assertNull(service.currentLogin());
        wallets.failLoad = false;
        loginAlice();
        assertEquals("alice", service.currentLogin());
    }

    @Test
    void importsOnlyTheActiveWalletAndReportsExistingOverspend() throws IOException {
        WalletSnapshot bob = new WalletSnapshot(List.of("Доход"), Map.of(),
                List.of(new Transaction(Kind.INCOME, "Доход", money("50"), TODAY, "")));
        wallets.snapshots = Map.of("bob", bob);
        loginAlice();
        service.createCategory("Старая");
        WalletSnapshot imported = new WalletSnapshot(List.of("Подарки"), Map.of("подарки", money("1")),
                List.of(new Transaction(Kind.EXPENSE, "Подарки", money("10"), TODAY, "")));

        assertEquals(2, service.importSnapshot(imported).size());
        assertEquals(imported, service.snapshot());
        service.logout();
        service.login("bob", PASSWORD);
        assertEquals(bob, service.snapshot());
    }

    private void loginAlice() throws IOException {
        service.login("alice", PASSWORD);
    }

    private Report all() {
        return service.report(List.of(), null, null);
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }

    private static final class MemoryAccounts implements AccountRepository {
        private final Map<String, Credential> credentials = new HashMap<>();

        @Override
        public Optional<Credential> find(String login) {
            return Optional.ofNullable(credentials.get(login));
        }

        @Override
        public void create(String login, Credential credential) {
            assertFalse(credentials.containsKey(login));
            credentials.put(login, credential);
        }
    }

    private static final class MemoryWallets implements WalletRepository {
        private Map<String, WalletSnapshot> snapshots = Map.of();
        private int loadCount;
        private boolean failLoad;
        private boolean failSave;

        @Override
        public Map<String, WalletSnapshot> load() throws IOException {
            loadCount++;
            if (failLoad) {
                throw new IOException("Ошибка чтения");
            }
            return snapshots;
        }

        @Override
        public void save(Map<String, WalletSnapshot> wallets) throws IOException {
            if (failSave) {
                throw new IOException("Ошибка записи");
            }
            snapshots = wallets;
        }
    }
}
