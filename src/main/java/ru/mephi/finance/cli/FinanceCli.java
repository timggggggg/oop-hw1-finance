package ru.mephi.finance.cli;

import ru.mephi.finance.core.FinanceService;
import ru.mephi.finance.core.Kind;
import ru.mephi.finance.infra.FinanceFiles;
import ru.mephi.finance.infra.WalletCsv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

final class FinanceCli {
    private static final String FILTER_USAGE = "[--category ИМЯ]... [--from ГГГГ-ММ-ДД] [--to ГГГГ-ММ-ДД]";
    private static final String HELP = """
            Учёт личных финансов

            Аккаунт
              register ЛОГИН                       Создать аккаунт
              login ЛОГИН                          Войти
              logout                               Сохранить кошелёк и выйти из аккаунта
              exit                                 Сохранить данные и завершить программу

            Категории и бюджеты
              category add ИМЯ                     Создать категорию
              category rename СТАРОЕ НОВОЕ          Переименовать категорию
              category delete ИМЯ                  Удалить свободную категорию
              budget set КАТЕГОРИЯ СУММА            Установить или изменить лимит
              budget clear КАТЕГОРИЯ               Снять лимит

            Операции
              income КАТЕГОРИЯ СУММА [--date ДАТА] [--note ТЕКСТ]
              expense КАТЕГОРИЯ СУММА [--date ДАТА] [--note ТЕКСТ]
              transfer ЛОГИН СУММА [--note ТЕКСТ]   Перевести деньги другому пользователю
              history                              Показать историю операций

            Отчёты и снимки
              stats %1$s
              report ФАЙЛ %1$s
              export ФАЙЛ                          Выгрузить снимок кошелька в CSV
              import ФАЙЛ --replace                Заменить кошелёк данными из CSV
              help                                 Показать эту справку

            Примеры
              category add "Коммунальные услуги"
              expense "Коммунальные услуги" 2500,50 --date 2026-11-12
              stats --category "Коммунальные услуги" --from 2026-11-01
              report "отчёт за ноябрь.txt" --from 2026-11-01 --to 2026-11-30
            """.formatted(FILTER_USAGE);

    private final FinanceService service;
    private final Path dataDirectory;
    private final BufferedReader input;
    private final PrintWriter output;
    private final Supplier<String> hiddenPassword;

    FinanceCli(FinanceService service, Path dataDirectory, BufferedReader input, PrintWriter output,
               Supplier<String> hiddenPassword) {
        this.service = service;
        this.dataDirectory = dataDirectory;
        this.input = input;
        this.output = output;
        this.hiddenPassword = hiddenPassword;
    }

    void run() throws IOException {
        output.println("Учёт личных финансов. Введите help для списка команд.");
        while (true) {
            String login = service.currentLogin();
            output.print(login == null ? "финансы> " : login + "> ");
            output.flush();
            String line = input.readLine();
            if (line == null) {
                finish();
                return;
            }
            try {
                List<String> tokens = CommandLine.split(line);
                if (tokens.isEmpty()) {
                    continue;
                }
                String command = tokens.get(0).toLowerCase(Locale.ROOT);
                List<String> args = tokens.subList(1, tokens.size());
                if (command.equals("exit")) {
                    CommandLine.requireCount(args, 0, "exit");
                    finish();
                    return;
                }
                execute(command, args);
            } catch (IllegalArgumentException e) {
                output.println("Ошибка: " + e.getMessage());
            } catch (IOException e) {
                output.println("Ошибка работы с файлом: " + e.getMessage());
            }
        }
    }

    private void finish() throws IOException {
        service.save();
        output.println("Работа завершена.");
    }

    private void execute(String command, List<String> args) throws IOException {
        switch (command) {
            case "help" -> {
                CommandLine.requireCount(args, 0, "help");
                output.print(HELP);
            }
            case "register", "login" -> authenticate(command, args);
            case "logout" -> {
                CommandLine.requireCount(args, 0, "logout");
                service.logout();
                output.println("Кошелёк сохранён, сеанс завершён.");
            }
            case "category" -> category(args);
            case "budget" -> budget(args);
            case "income" -> operation(Kind.INCOME, args);
            case "expense" -> operation(Kind.EXPENSE, args);
            case "transfer" -> transfer(args);
            case "stats" -> {
                var filter = parseFilters(args);
                output.print(ReportFormatter.summary(service.report(filter.categories(), filter.from(), filter.to())));
            }
            case "history" -> {
                CommandLine.requireCount(args, 0, "history");
                output.print(ReportFormatter.history(service.history()));
            }
            case "report" -> report(args);
            case "export" -> exportSnapshot(args);
            case "import" -> importSnapshot(args);
            default -> throw new IllegalArgumentException("Неизвестная команда. Список команд: help.");
        }
    }

    private void authenticate(String command, List<String> args) throws IOException {
        CommandLine.requireCount(args, 1, command + " ЛОГИН");
        if (service.currentLogin() != null) {
            throw new IllegalArgumentException("Сначала завершите текущий сеанс командой logout.");
        }
        output.print("Пароль: ");
        output.flush();
        String password = hiddenPassword == null ? input.readLine() : hiddenPassword.get();
        if (hiddenPassword == null) {
            output.println();
        }
        if (password == null) {
            throw new IllegalArgumentException("Ввод пароля прерван.");
        }
        if (command.equals("register")) {
            service.register(args.get(0), password);
            output.println("Аккаунт создан. Для входа используйте login " + args.get(0) + ".");
        } else {
            service.login(args.get(0), password);
            output.println("Кошелёк пользователя " + service.currentLogin() + " открыт.");
        }
    }

    private void category(List<String> args) {
        if (args.isEmpty()) {
            throw new IllegalArgumentException("Формат команды: category add|rename|delete …");
        }
        switch (args.get(0)) {
            case "add" -> {
                CommandLine.requireCount(args, 2, "category add ИМЯ");
                service.createCategory(args.get(1));
                output.println("Категория создана.");
            }
            case "rename" -> {
                CommandLine.requireCount(args, 3, "category rename СТАРОЕ НОВОЕ");
                service.renameCategory(args.get(1), args.get(2));
                output.println("Категория переименована.");
            }
            case "delete" -> {
                CommandLine.requireCount(args, 2, "category delete ИМЯ");
                service.deleteCategory(args.get(1));
                output.println("Категория удалена.");
            }
            default -> throw new IllegalArgumentException("Допустимые действия с категориями: add, rename, delete.");
        }
    }

    private void budget(List<String> args) {
        if (args.isEmpty()) {
            throw new IllegalArgumentException("Формат команды: budget set|clear …");
        }
        switch (args.get(0)) {
            case "set" -> {
                CommandLine.requireCount(args, 3, "budget set КАТЕГОРИЯ СУММА");
                List<String> notices = service.setBudget(args.get(1), CommandLine.amount(args.get(2)));
                output.println("Лимит установлен.");
                printNotices(notices);
            }
            case "clear" -> {
                CommandLine.requireCount(args, 2, "budget clear КАТЕГОРИЯ");
                service.clearBudget(args.get(1));
                output.println("Лимит снят.");
            }
            default -> throw new IllegalArgumentException("Допустимые действия с бюджетом: set, clear.");
        }
    }

    private void operation(Kind kind, List<String> args) {
        String command = kind == Kind.INCOME ? "income" : "expense";
        if (args.size() < 2) {
            throw new IllegalArgumentException("Формат команды: " + command
                    + " КАТЕГОРИЯ СУММА [--date ДАТА] [--note ТЕКСТ]");
        }
        BigDecimal amount = CommandLine.amount(args.get(1));
        LocalDate date = null;
        String note = null;
        for (int index = 2; index < args.size(); index += 2) {
            String option = args.get(index);
            if (option.equals("--date") && date == null) {
                date = CommandLine.date(CommandLine.optionValue(args, index));
            } else if (option.equals("--note") && note == null) {
                note = CommandLine.optionValue(args, index);
            } else {
                throw CommandLine.unexpectedOption(option);
            }
        }
        List<String> notices = service.add(kind, args.get(0), amount, date, note == null ? "" : note);
        output.println(kind == Kind.INCOME ? "Доход добавлен." : "Расход добавлен.");
        printNotices(notices);
    }

    private void transfer(List<String> args) throws IOException {
        if (args.size() != 2 && (args.size() != 4 || !args.get(2).equals("--note"))) {
            throw new IllegalArgumentException("Формат команды: transfer ЛОГИН СУММА [--note ТЕКСТ]");
        }
        String note = args.size() == 4 ? args.get(3) : "";
        List<String> notices = service.transfer(args.get(0), CommandLine.amount(args.get(1)), note);
        output.println("Перевод выполнен.");
        printNotices(notices);
    }

    private void report(List<String> args) throws IOException {
        if (args.isEmpty()) {
            throw new IllegalArgumentException("Формат команды: report ФАЙЛ " + FILTER_USAGE);
        }
        var filter = parseFilters(args.subList(1, args.size()));
        String summary = ReportFormatter.summary(service.report(filter.categories(), filter.from(), filter.to()));
        Path path = filePath(args.get(0));
        FinanceFiles.writeReport(path, dataDirectory, summary);
        output.println("Отчёт записан в " + path + ".");
    }

    private void exportSnapshot(List<String> args) throws IOException {
        CommandLine.requireCount(args, 1, "export ФАЙЛ");
        var snapshot = service.snapshot();
        Path path = filePath(args.get(0));
        FinanceFiles.checkExportPath(path, dataDirectory);
        WalletCsv.exportSnapshot(path, snapshot);
        output.println("Снимок кошелька записан в " + path + ".");
    }

    private void importSnapshot(List<String> args) throws IOException {
        CommandLine.requireCount(args, 2, "import ФАЙЛ --replace");
        if (!args.get(1).equals("--replace")) {
            throw new IllegalArgumentException("Укажите --replace для замены текущего кошелька.");
        }
        if (service.currentLogin() == null) {
            throw new IllegalArgumentException("Сначала войдите в аккаунт командой login.");
        }
        List<String> notices = service.importSnapshot(WalletCsv.importSnapshot(filePath(args.get(0))));
        output.println("Снимок загружен в текущий кошелёк.");
        printNotices(notices);
    }

    private void printNotices(List<String> notices) {
        notices.forEach(notice -> output.println("Внимание: " + notice));
    }

    private static Path filePath(String name) {
        if (name.isBlank()) {
            throw new IllegalArgumentException("Укажите путь к файлу.");
        }
        return Path.of(name);
    }

    private static Filters parseFilters(List<String> args) {
        List<String> categories = new ArrayList<>();
        LocalDate from = null;
        LocalDate to = null;
        for (int index = 0; index < args.size(); index += 2) {
            String option = args.get(index);
            if (option.equals("--category")) {
                categories.add(CommandLine.optionValue(args, index));
            } else if (option.equals("--from") && from == null) {
                from = CommandLine.date(CommandLine.optionValue(args, index));
            } else if (option.equals("--to") && to == null) {
                to = CommandLine.date(CommandLine.optionValue(args, index));
            } else {
                throw CommandLine.unexpectedOption(option);
            }
        }
        return new Filters(categories, from, to);
    }

    private record Filters(List<String> categories, LocalDate from, LocalDate to) {
    }
}
