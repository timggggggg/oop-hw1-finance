package ru.mephi.finance.infra;

import ru.mephi.finance.core.FinanceInput;
import ru.mephi.finance.core.Kind;
import ru.mephi.finance.core.Transaction;
import ru.mephi.finance.core.WalletSnapshot;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class WalletCsv {
    private static final List<String> SNAPSHOT_HEADER = List.of("record_v1", "name", "kind", "amount", "date", "note");
    private static final List<String> STORAGE_HEADER = List.of("storage_v1", "name", "kind", "amount", "date", "note");
    private static final Pattern DECIMAL = Pattern.compile("[0-9]+(?:\\.[0-9]{1,2})?");

    private WalletCsv() {
    }

    public static WalletSnapshot importSnapshot(Path path) throws IOException {
        List<List<String>> rows = readRows(path, SNAPSHOT_HEADER);
        WalletBuilder wallet = new WalletBuilder();
        for (int index = 1; index < rows.size(); index++) {
            readEntry(path, index, rows.get(index), wallet);
        }
        return buildWallet(path, wallet);
    }

    public static void exportSnapshot(Path path, WalletSnapshot snapshot) throws IOException {
        StringBuilder output = new StringBuilder();
        Csv.append(output, SNAPSHOT_HEADER.toArray(String[]::new));
        appendWallet(output, snapshot);
        FinanceFiles.writeAtomic(path, output.toString());
    }

    static Map<String, WalletSnapshot> loadWallets(Path path) throws IOException {
        List<List<String>> rows = readRows(path, STORAGE_HEADER);
        Map<String, WalletBuilder> builders = new LinkedHashMap<>();
        WalletBuilder current = null;
        for (int index = 1; index < rows.size(); index++) {
            List<String> row = rows.get(index);
            if (row.get(0).equals("wallet")) {
                current = startWallet(path, index, row, builders);
            } else if (current == null) {
                throw invalidRow(path, index, "Сначала должна быть строка с логином владельца.", null);
            } else {
                readEntry(path, index, row, current);
            }
        }
        Map<String, WalletSnapshot> wallets = new LinkedHashMap<>();
        for (Map.Entry<String, WalletBuilder> entry : builders.entrySet()) {
            wallets.put(entry.getKey(), buildWallet(path, entry.getValue()));
        }
        return wallets;
    }

    static void saveWallets(Path path, Map<String, WalletSnapshot> wallets) throws IOException {
        StringBuilder output = new StringBuilder();
        Csv.append(output, STORAGE_HEADER.toArray(String[]::new));
        for (Map.Entry<String, WalletSnapshot> entry : wallets.entrySet()) {
            String login = entry.getKey();
            if (!FinanceInput.isCanonicalLogin(login)) {
                throw new IllegalArgumentException("Некорректный логин владельца кошелька.");
            }
            Csv.append(output, "wallet", login, "", "", "", "");
            appendWallet(output, entry.getValue());
        }
        FinanceFiles.writeAtomic(path, output.toString());
    }

    private static List<List<String>> readRows(Path path, List<String> header) throws IOException {
        List<List<String>> rows = Csv.read(path);
        if (rows.isEmpty() || !rows.get(0).equals(header)) {
            throw new IOException("Неизвестный формат файла кошелька: " + path);
        }
        return rows;
    }

    private static WalletBuilder startWallet(Path path, int index, List<String> row,
                                             Map<String, WalletBuilder> builders) throws IOException {
        try {
            checkSize(row);
            checkUnused(row, 2, 3, 4, 5);
            String login = row.get(1);
            if (!FinanceInput.isCanonicalLogin(login)) {
                throw new IllegalArgumentException("Некорректный логин владельца кошелька.");
            }
            WalletBuilder builder = new WalletBuilder();
            if (builders.putIfAbsent(login, builder) != null) {
                throw new IllegalArgumentException("Кошелёк этого пользователя уже есть в файле.");
            }
            return builder;
        } catch (IllegalArgumentException invalid) {
            throw invalidRow(path, index, invalid.getMessage(), invalid);
        }
    }

    private static void readEntry(Path path, int index, List<String> row, WalletBuilder wallet) throws IOException {
        try {
            checkSize(row);
            String name = row.get(1);
            switch (row.get(0)) {
                case "category" -> {
                    checkUnused(row, 2, 3, 4, 5);
                    wallet.categories.add(name);
                }
                case "budget" -> {
                    checkUnused(row, 2, 4, 5);
                    if (wallet.budgets.putIfAbsent(name, parseAmount(row.get(3))) != null) {
                        throw new IllegalArgumentException("Бюджет для этой категории уже есть в файле.");
                    }
                }
                case "operation" -> wallet.transactions.add(new Transaction(parseKind(row.get(2)), name,
                        parseAmount(row.get(3)), LocalDate.parse(row.get(4)), row.get(5)));
                default -> throw new IllegalArgumentException("Неизвестный тип записи.");
            }
        } catch (DateTimeException invalid) {
            throw invalidRow(path, index, "Ожидается дата в формате ГГГГ-ММ-ДД.", invalid);
        } catch (IllegalArgumentException invalid) {
            throw invalidRow(path, index, invalid.getMessage(), invalid);
        }
    }

    private static void checkSize(List<String> row) {
        if (row.size() != SNAPSHOT_HEADER.size()) {
            throw new IllegalArgumentException("Ожидается шесть полей.");
        }
    }

    private static void checkUnused(List<String> row, int... indexes) {
        for (int index : indexes) {
            if (!row.get(index).isEmpty()) {
                throw new IllegalArgumentException("Лишнее значение в записи.");
            }
        }
    }

    private static Kind parseKind(String value) {
        return switch (value) {
            case "INCOME" -> Kind.INCOME;
            case "EXPENSE" -> Kind.EXPENSE;
            default -> throw new IllegalArgumentException("Тип операции должен быть INCOME или EXPENSE.");
        };
    }

    private static BigDecimal parseAmount(String value) {
        if (!DECIMAL.matcher(value).matches()) {
            throw new IllegalArgumentException("Ожидается сумма с точкой и не более чем двумя десятичными знаками.");
        }
        return new BigDecimal(value);
    }

    private static void appendWallet(StringBuilder output, WalletSnapshot wallet) {
        for (String category : wallet.categories()) {
            Csv.append(output, "category", category, "", "", "", "");
        }
        wallet.budgets().forEach((category, limit) ->
                Csv.append(output, "budget", category, "", limit.toPlainString(), "", ""));
        for (Transaction transaction : wallet.transactions()) {
            Csv.append(output, "operation", transaction.category(), transaction.kind().name(),
                    transaction.amount().toPlainString(), transaction.date().toString(), transaction.note());
        }
    }

    private static WalletSnapshot buildWallet(Path path, WalletBuilder builder) throws IOException {
        try {
            return new WalletSnapshot(builder.categories, builder.budgets, builder.transactions);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Некорректные данные кошелька в файле " + path + ". " + invalid.getMessage(), invalid);
        }
    }

    private static IOException invalidRow(Path path, int index, String reason, Throwable cause) {
        return new IOException("Некорректная запись " + (index + 1) + " в файле " + path + ". " + reason, cause);
    }

    private static final class WalletBuilder {
        private final List<String> categories = new ArrayList<>();
        private final Map<String, BigDecimal> budgets = new LinkedHashMap<>();
        private final List<Transaction> transactions = new ArrayList<>();
    }
}
