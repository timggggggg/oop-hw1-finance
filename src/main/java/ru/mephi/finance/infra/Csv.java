package ru.mephi.finance.infra;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class Csv {
    private Csv() {
    }

    static List<List<String>> read(Path path) throws IOException {
        String content = Files.readString(path, StandardCharsets.UTF_8);
        try {
            return new Parser(content).read();
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Некорректный CSV в файле " + path + ". " + invalid.getMessage(), invalid);
        }
    }

    static void append(StringBuilder output, String... fields) {
        for (int index = 0; index < fields.length; index++) {
            if (index > 0) {
                output.append(',');
            }
            String value = fields[index];
            if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                    || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                output.append('"').append(value.replace("\"", "\"\"")).append('"');
            } else {
                output.append(value);
            }
        }
        output.append("\r\n");
    }

    private static final class Parser {
        private final String input;
        private int offset;
        private int recordNumber;

        private Parser(String input) {
            this.input = input;
            if (!input.isEmpty() && input.charAt(0) == '\uFEFF') {
                offset = 1;
            }
        }

        private List<List<String>> read() {
            List<List<String>> rows = new ArrayList<>();
            while (hasNext()) {
                recordNumber++;
                List<String> row = new ArrayList<>();
                do {
                    row.add(readField());
                } while (consume(','));
                if (consume('\r')) {
                    consume('\n');
                } else if (hasNext() && !consume('\n')) {
                    throw invalid("Ожидается разделитель полей или конец строки.");
                }
                rows.add(row);
            }
            return rows;
        }

        private String readField() {
            if (consume('"')) {
                return readQuotedField();
            }
            int start = offset;
            while (hasNext()) {
                char character = input.charAt(offset);
                if (character == ',' || character == '\r' || character == '\n') {
                    break;
                }
                if (character == '"') {
                    throw invalid("Кавычка внутри поля без экранирования.");
                }
                offset++;
            }
            return input.substring(start, offset);
        }

        private String readQuotedField() {
            StringBuilder value = new StringBuilder();
            while (hasNext()) {
                char character = input.charAt(offset++);
                if (character == '"' && !consume('"')) {
                    return value.toString();
                }
                value.append(character);
            }
            throw invalid("Поле в кавычках не закрыто.");
        }

        private boolean consume(char expected) {
            if (hasNext() && input.charAt(offset) == expected) {
                offset++;
                return true;
            }
            return false;
        }

        private boolean hasNext() {
            return offset < input.length();
        }

        private IllegalArgumentException invalid(String reason) {
            return new IllegalArgumentException("Запись " + recordNumber + ". " + reason);
        }
    }
}
