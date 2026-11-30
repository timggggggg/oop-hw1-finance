package ru.mephi.finance.cli;

import ru.mephi.finance.core.Kind;
import ru.mephi.finance.core.Report;
import ru.mephi.finance.core.Transaction;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class ReportFormatter {
    private ReportFormatter() {
    }

    static String summary(Report report) {
        StringBuilder text = new StringBuilder();
        text.append("Общий доход: ").append(amount(report.income())).append('\n');
        text.append("Общие расходы: ").append(amount(report.expense())).append('\n');
        text.append("Баланс по отчёту: ").append(amount(report.balance())).append('\n');
        if (report.operationCount() == 0) {
            text.append("Операций по заданным условиям нет.\n");
        }
        if (!report.categories().isEmpty()) {
            text.append('\n');
            text.append("Текущий остаток бюджета учитывает все расходы категории.\n");
            List<List<String>> rows = new ArrayList<>();
            rows.add(List.of("Категория", "Доходы", "Расходы", "Бюджет", "Остаток"));
            for (var category : report.categories()) {
                rows.add(List.of(category.name(), amount(category.income()), amount(category.expense()),
                        amount(category.budget()), amount(category.remaining())));
            }
            appendTable(text, rows, Set.of(1, 2, 3, 4));
        }
        return text.toString();
    }

    static String history(List<Transaction> entries) {
        if (entries.isEmpty()) {
            return "История операций пуста.\n";
        }
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("Дата", "Операция", "Категория", "Сумма", "Примечание"));
        for (Transaction entry : entries) {
            rows.add(List.of(entry.date().toString(), entry.kind() == Kind.INCOME ? "Доход" : "Расход",
                    entry.category(), amount(entry.amount()), entry.note()));
        }
        StringBuilder text = new StringBuilder();
        appendTable(text, rows, Set.of(3));
        return text.toString();
    }

    private static String amount(BigDecimal value) {
        return value == null ? "—" : value.toPlainString();
    }

    private static void appendTable(StringBuilder text, List<List<String>> rows, Set<Integer> rightAligned) {
        int[] widths = new int[rows.get(0).size()];
        for (List<String> row : rows) {
            for (int index = 0; index < widths.length; index++) {
                String cell = row.get(index);
                widths[index] = Math.max(widths[index], cell.codePointCount(0, cell.length()));
            }
        }
        appendRow(text, rows.get(0), widths, rightAligned);
        for (int index = 0; index < widths.length; index++) {
            if (index > 0) {
                text.append("-+-");
            }
            text.append("-".repeat(widths[index]));
        }
        text.append('\n');
        for (int index = 1; index < rows.size(); index++) {
            appendRow(text, rows.get(index), widths, rightAligned);
        }
    }

    private static void appendRow(StringBuilder text, List<String> row, int[] widths, Set<Integer> rightAligned) {
        for (int index = 0; index < widths.length; index++) {
            if (index > 0) {
                text.append(" | ");
            }
            String cell = row.get(index);
            int padding = widths[index] - cell.codePointCount(0, cell.length());
            if (rightAligned.contains(index)) {
                text.append(" ".repeat(padding)).append(cell);
            } else {
                text.append(cell);
                if (index < widths.length - 1) {
                    text.append(" ".repeat(padding));
                }
            }
        }
        text.append('\n');
    }
}
