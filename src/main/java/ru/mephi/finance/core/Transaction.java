package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.time.LocalDate;

public record Transaction(Kind kind, String category, BigDecimal amount, LocalDate date, String note) {
    public Transaction {
        if (kind == null || date == null) {
            throw new FinanceException("Для операции нужны тип и дата.");
        }
        if (date.getYear() < 1 || date.getYear() > 9999) {
            throw new FinanceException("Год операции должен быть в диапазоне 0001–9999.");
        }
        category = FinanceInput.category(category);
        amount = FinanceInput.money(amount, false);
        note = FinanceInput.note(note);
    }
}
