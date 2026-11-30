package ru.mephi.finance.cli;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

final class CommandLine {
    private CommandLine() {
    }

    static List<String> split(String line) {
        List<String> values = new ArrayList<>();
        int position = 0;
        while (position < line.length()) {
            if (Character.isWhitespace(line.charAt(position))) {
                position++;
                continue;
            }
            if (line.charAt(position) == '"') {
                position = readQuoted(line, position + 1, values);
            } else {
                int start = position;
                while (position < line.length() && !Character.isWhitespace(line.charAt(position))) {
                    if (line.charAt(position) == '"') {
                        throw new IllegalArgumentException("Заключите весь аргумент в двойные кавычки.");
                    }
                    position++;
                }
                values.add(line.substring(start, position));
            }
        }
        return values;
    }

    private static int readQuoted(String line, int position, List<String> values) {
        StringBuilder value = new StringBuilder();
        while (position < line.length()) {
            char character = line.charAt(position++);
            if (character != '"') {
                value.append(character);
            } else if (position < line.length() && line.charAt(position) == '"') {
                value.append('"');
                position++;
            } else {
                if (position < line.length() && !Character.isWhitespace(line.charAt(position))) {
                    throw new IllegalArgumentException("После закрывающей кавычки нужен пробел.");
                }
                values.add(value.toString());
                return position;
            }
        }
        throw new IllegalArgumentException("Закройте двойную кавычку.");
    }

    static void requireCount(List<String> args, int count, String usage) {
        if (args.size() != count) {
            throw new IllegalArgumentException("Формат команды: " + usage);
        }
    }

    static BigDecimal amount(String value) {
        if (!value.matches("[0-9]{1,18}(?:[.,][0-9]{1,2})?")) {
            throw new IllegalArgumentException("Введите сумму с 1–18 цифрами до разделителя и не более двух после него.");
        }
        return new BigDecimal(value.replace(',', '.'));
    }

    static LocalDate date(String value) {
        try {
            if (value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                LocalDate date = LocalDate.parse(value);
                if (date.getYear() >= 1) {
                    return date;
                }
            }
        } catch (DateTimeParseException ignored) {
            // Use the same input error for malformed and impossible dates.
        }
        throw new IllegalArgumentException("Введите существующую дату в формате ГГГГ-ММ-ДД.");
    }

    static String optionValue(List<String> args, int index) {
        String option = args.get(index);
        if (index + 1 == args.size()) {
            throw new IllegalArgumentException("Укажите значение для " + option + ".");
        }
        return args.get(index + 1);
    }

    static IllegalArgumentException unexpectedOption(String option) {
        return new IllegalArgumentException("Неизвестный или повторный параметр: " + option);
    }
}
