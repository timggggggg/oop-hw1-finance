package ru.mephi.finance.core;

import java.math.BigDecimal;

public record CategorySummary(String name, BigDecimal income, BigDecimal expense,
                              BigDecimal budget, BigDecimal remaining) {
}
