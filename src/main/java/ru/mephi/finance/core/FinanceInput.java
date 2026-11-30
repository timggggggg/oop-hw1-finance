package ru.mephi.finance.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Pattern;

public final class FinanceInput {
    static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final Pattern LOGIN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{2,31}");

    private FinanceInput() {
    }

    static String login(String value) {
        if (value == null || !LOGIN.matcher(value).matches()) {
            throw new FinanceException("Логин должен содержать от 3 до 32 латинских букв, цифр, точек, дефисов или подчёркиваний и начинаться с буквы или цифры.");
        }
        return key(value);
    }

    public static boolean isCanonicalLogin(String value) {
        return value != null && LOGIN.matcher(value).matches() && key(value).equals(value);
    }

    static String category(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 80 || hasControlCharacters(value)) {
            throw new FinanceException("Название категории должно содержать от 1 до 80 символов без управляющих знаков.");
        }
        return value.strip();
    }

    static String note(String value) {
        if (value == null) {
            return "";
        }
        if (value.length() > 250 || hasControlCharacters(value)) {
            throw new FinanceException("Примечание может содержать до 250 символов без управляющих знаков.");
        }
        return value;
    }

    static BigDecimal money(BigDecimal value, boolean zeroAllowed) {
        if (value == null || value.signum() < 0 || (!zeroAllowed && value.signum() == 0)) {
            throw new FinanceException(zeroAllowed ? "Лимит бюджета должен быть неотрицательным." : "Сумма должна быть больше нуля.");
        }
        if (value.signum() == 0) {
            return ZERO;
        }
        if (value.precision() - (long) value.scale() > 18 || value.stripTrailingZeros().scale() > 2) {
            throw new FinanceException("Допускается до 18 цифр до запятой и до двух знаков после неё.");
        }
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static boolean hasControlCharacters(String value) {
        return value.codePoints().anyMatch(Character::isISOControl);
    }
}
