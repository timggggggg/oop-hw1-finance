package ru.mephi.finance.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WalletSnapshotTest {
    private static final LocalDate DATE = LocalDate.of(2026, 11, 30);

    @Test
    void snapshotTakesImmutableCopiesAndUsesCanonicalNames() {
        List<String> categories = new ArrayList<>(List.of("Еда"));
        Map<String, BigDecimal> budgets = new HashMap<>(Map.of("еда", BigDecimal.TEN));
        List<Transaction> transactions = new ArrayList<>(List.of(transaction("ЕДА")));
        WalletSnapshot snapshot = new WalletSnapshot(categories, budgets, transactions);
        categories.clear();
        budgets.clear();
        transactions.clear();

        assertEquals(List.of("Еда"), snapshot.categories());
        assertEquals(Map.of("Еда", new BigDecimal("10.00")), snapshot.budgets());
        assertEquals(List.of(transaction("Еда")), snapshot.transactions());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.categories().add("Такси"));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.budgets().clear());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.transactions().clear());
    }

    @Test
    void rejectsOrphanedOrDuplicateSnapshotRecords() {
        assertThrows(FinanceException.class,
                () -> new WalletSnapshot(List.of("Еда", "еда"), Map.of(), List.of()));
        assertThrows(FinanceException.class,
                () -> new WalletSnapshot(List.of("Еда"), Map.of("Еда", BigDecimal.ONE, "ЕДА", BigDecimal.TEN), List.of()));
        assertThrows(FinanceException.class,
                () -> new WalletSnapshot(List.of(), Map.of("Нет", BigDecimal.ONE), List.of()));
        assertThrows(FinanceException.class,
                () -> new WalletSnapshot(List.of(), Map.of(), List.of(transaction("Нет"))));
    }

    @Test
    void rejectsMalformedCredentialsAndDefinesCanonicalLoginFormat() {
        assertThrows(FinanceException.class, () -> new Credential("", ""));
        assertThrows(FinanceException.class, () -> new Credential("-".repeat(24), "-".repeat(44)));
        assertTrue(FinanceInput.isCanonicalLogin("new.user_01"));
        assertFalse(FinanceInput.isCanonicalLogin("New.user_01"));
        assertFalse(FinanceInput.isCanonicalLogin("../data"));
    }

    private static Transaction transaction(String name) {
        return new Transaction(Kind.EXPENSE, name, BigDecimal.ONE, DATE, "Пример");
    }
}
