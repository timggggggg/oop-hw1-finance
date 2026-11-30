package ru.mephi.finance.core;

public final class FinanceException extends IllegalArgumentException {
    private static final long serialVersionUID = 1L;

    public FinanceException(String message) {
        super(message);
    }
}
