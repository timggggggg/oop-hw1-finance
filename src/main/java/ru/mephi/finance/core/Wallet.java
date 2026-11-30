package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class Wallet {
    private final Map<String, String> names = new LinkedHashMap<>();
    private final Map<String, BigDecimal> budgets = new LinkedHashMap<>();
    private final List<Transaction> transactions;

    Wallet(WalletSnapshot snapshot) {
        for (String name : snapshot.categories()) {
            names.put(FinanceInput.key(name), name);
        }
        snapshot.budgets().forEach((name, limit) -> budgets.put(FinanceInput.key(name), limit));
        transactions = new ArrayList<>(snapshot.transactions());
    }

    String category(String input) {
        String candidate = FinanceInput.category(input);
        String name = names.get(FinanceInput.key(candidate));
        if (name == null) {
            throw new FinanceException("Категория «" + candidate + "» не найдена.");
        }
        return name;
    }

    String nameOrDefault(String name) {
        return names.getOrDefault(FinanceInput.key(name), name);
    }

    void addCategoryIfMissing(String name) {
        names.putIfAbsent(FinanceInput.key(name), name);
    }

    void createCategory(String input) {
        String name = FinanceInput.category(input);
        if (names.putIfAbsent(FinanceInput.key(name), name) != null) {
            throw new FinanceException("Категория «" + name + "» уже существует.");
        }
    }

    void renameCategory(String oldName, String input) {
        String oldCategory = category(oldName);
        String newCategory = FinanceInput.category(input);
        if (oldCategory.equals(newCategory)) {
            return;
        }
        String oldKey = FinanceInput.key(oldCategory);
        String newKey = FinanceInput.key(newCategory);
        if (!oldKey.equals(newKey)) {
            if (names.containsKey(newKey)) {
                throw new FinanceException("Категория «" + newCategory + "» уже существует.");
            }
            names.remove(oldKey);
            BigDecimal limit = budgets.remove(oldKey);
            if (limit != null) {
                budgets.put(newKey, limit);
            }
        }
        names.put(newKey, newCategory);
        transactions.replaceAll(transaction -> transaction.category().equals(oldCategory)
                ? new Transaction(transaction.kind(), newCategory, transaction.amount(), transaction.date(), transaction.note())
                : transaction);
    }

    void deleteCategory(String input) {
        String name = category(input);
        if (transactions.stream().anyMatch(transaction -> transaction.category().equals(name))) {
            throw new FinanceException("Нельзя удалить категорию «" + name + "», пока в ней есть операции.");
        }
        String key = FinanceInput.key(name);
        if (budgets.containsKey(key)) {
            throw new FinanceException("Перед удалением категории «" + name + "» снимите её бюджет.");
        }
        names.remove(key);
    }

    void setBudget(String name, BigDecimal limit) {
        budgets.put(FinanceInput.key(category(name)), FinanceInput.money(limit, true));
    }

    void clearBudget(String name) {
        String category = category(name);
        if (budgets.remove(FinanceInput.key(category)) == null) {
            throw new FinanceException("У категории «" + category + "» нет бюджета.");
        }
    }

    void add(Transaction transaction) {
        transactions.add(transaction);
    }

    List<Transaction> history() {
        return List.copyOf(transactions);
    }

    WalletSnapshot snapshot() {
        Map<String, BigDecimal> limits = new LinkedHashMap<>();
        names.forEach((key, name) -> {
            if (budgets.containsKey(key)) {
                limits.put(name, budgets.get(key));
            }
        });
        return new WalletSnapshot(List.copyOf(names.values()), limits, transactions);
    }

    BigDecimal balance() {
        BigDecimal balance = FinanceInput.ZERO;
        for (Transaction transaction : transactions) {
            BigDecimal change = transaction.kind() == Kind.INCOME ? transaction.amount() : transaction.amount().negate();
            balance = balance.add(change);
        }
        return balance;
    }

    Report report(List<String> selected, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new FinanceException("Начальная дата должна быть не позже конечной.");
        }
        Map<String, Totals> totals = new LinkedHashMap<>();
        List<String> categories = selected.isEmpty() ? List.copyOf(names.values()) : selected;
        for (String input : categories) {
            totals.computeIfAbsent(category(input), ignored -> new Totals());
        }
        for (Transaction transaction : transactions) {
            Totals categoryTotals = totals.get(transaction.category());
            if (categoryTotals != null) {
                categoryTotals.record(transaction, within(transaction.date(), from, to));
            }
        }

        BigDecimal income = FinanceInput.ZERO;
        BigDecimal expense = FinanceInput.ZERO;
        List<CategorySummary> summaries = new ArrayList<>();
        int operationCount = 0;
        for (var entry : totals.entrySet()) {
            String name = entry.getKey();
            Totals value = entry.getValue();
            income = income.add(value.income);
            expense = expense.add(value.expense);
            operationCount += value.count;
            BigDecimal limit = budgets.get(FinanceInput.key(name));
            BigDecimal remaining = limit == null ? null : limit.subtract(value.lifetimeExpense);
            summaries.add(new CategorySummary(name, value.income, value.expense, limit, remaining));
        }
        return new Report(income, expense, summaries, operationCount);
    }

    private static boolean within(LocalDate date, LocalDate from, LocalDate to) {
        return (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
    }

    private static final class Totals {
        private BigDecimal income = FinanceInput.ZERO;
        private BigDecimal expense = FinanceInput.ZERO;
        private BigDecimal lifetimeExpense = FinanceInput.ZERO;
        private int count;

        void record(Transaction transaction, boolean withinPeriod) {
            if (transaction.kind() == Kind.EXPENSE) {
                lifetimeExpense = lifetimeExpense.add(transaction.amount());
                if (withinPeriod) {
                    expense = expense.add(transaction.amount());
                }
            } else if (withinPeriod) {
                income = income.add(transaction.amount());
            }
            if (withinPeriod) {
                count++;
            }
        }
    }
}
