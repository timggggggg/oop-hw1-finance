package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record WalletSnapshot(List<String> categories, Map<String, BigDecimal> budgets,
                             List<Transaction> transactions) {
    public WalletSnapshot {
        if (categories == null || budgets == null || transactions == null) {
            throw new FinanceException("В снимке кошелька должны присутствовать категории, бюджеты и операции.");
        }
        Map<String, String> names = new LinkedHashMap<>();
        for (String category : categories) {
            String name = FinanceInput.category(category);
            if (names.putIfAbsent(FinanceInput.key(name), name) != null) {
                throw new FinanceException("Повторяющаяся категория «" + name + "».");
            }
        }
        Map<String, BigDecimal> limits = new LinkedHashMap<>();
        for (var entry : budgets.entrySet()) {
            String name = knownName(names, entry.getKey());
            BigDecimal limit = FinanceInput.money(entry.getValue(), true);
            if (limits.putIfAbsent(name, limit) != null) {
                throw new FinanceException("Повторяющийся бюджет категории «" + name + "».");
            }
        }
        categories = List.copyOf(names.values());
        budgets = Collections.unmodifiableMap(limits);
        transactions = transactions.stream().map(transaction -> canonicalTransaction(names, transaction)).toList();
    }

    public static WalletSnapshot empty() {
        return new WalletSnapshot(List.of(), Map.of(), List.of());
    }

    private static String knownName(Map<String, String> names, String category) {
        String name = names.get(FinanceInput.key(FinanceInput.category(category)));
        if (name == null) {
            throw new FinanceException("Категория «" + category + "» не найдена.");
        }
        return name;
    }

    private static Transaction canonicalTransaction(Map<String, String> names, Transaction transaction) {
        if (transaction == null) {
            throw new FinanceException("В снимке кошелька обнаружена пустая операция.");
        }
        String name = knownName(names, transaction.category());
        if (name.equals(transaction.category())) {
            return transaction;
        }
        return new Transaction(transaction.kind(), name, transaction.amount(), transaction.date(), transaction.note());
    }
}
