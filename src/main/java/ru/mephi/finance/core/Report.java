package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.util.List;

public record Report(BigDecimal income, BigDecimal expense, List<CategorySummary> categories, int operationCount) {
    public Report {
        categories = List.copyOf(categories);
    }

    public BigDecimal balance() {
        return income.subtract(expense);
    }
}
