package ru.mephi.finance.cli;

import ru.mephi.finance.core.FinanceService;
import ru.mephi.finance.infra.DataDirectoryLock;
import ru.mephi.finance.infra.FileAccountRepository;
import ru.mephi.finance.infra.FileWalletRepository;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.function.Supplier;

public final class Main {
    private static final String USAGE = "Запуск: java -jar target/personal-finance.jar [каталог_данных]";

    private Main() {
    }

    public static void main(String[] args) {
        Console console = System.console();
        PrintWriter output = console == null
                ? new PrintWriter(System.out, true, StandardCharsets.UTF_8) : console.writer();
        if (args.length == 1 && args[0].equals("--help")) {
            output.println(USAGE);
            output.flush();
            return;
        }
        if (args.length > 1 || (args.length == 1 && args[0].isBlank())) {
            output.println(USAGE);
            output.flush();
            System.exit(2);
            return;
        }

        Reader reader = console == null
                ? new InputStreamReader(System.in, StandardCharsets.UTF_8) : console.reader();
        Supplier<String> passwordReader = console == null ? null : () -> readPassword(console);
        try {
            Path directory = Path.of(args.length == 1 ? args[0] : "data");
            var lock = DataDirectoryLock.open(directory);
            try (lock) {
                var service = new FinanceService(new FileAccountRepository(directory),
                        new FileWalletRepository(directory), Clock.systemDefaultZone());
                new FinanceCli(service, directory, new BufferedReader(reader), output, passwordReader).run();
            }
            output.flush();
        } catch (IOException | IllegalArgumentException e) {
            output.println("Ошибка: " + e.getMessage());
            output.flush();
            System.exit(1);
        }
    }

    private static String readPassword(Console console) {
        char[] password = console.readPassword();
        if (password == null) {
            return null;
        }
        try {
            return new String(password);
        } finally {
            Arrays.fill(password, '\0');
        }
    }
}
