package ru.mephi.finance.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.mephi.finance.core.FinanceService;
import ru.mephi.finance.infra.FileAccountRepository;
import ru.mephi.finance.infra.FileWalletRepository;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinanceCliTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path temporary;

    @Test
    void lessonExampleReportsExactTotalsAndBudgetRemaindersAfterRestart() throws IOException {
        String setup = run("""
                register alisa
                example-password
                login alisa
                example-password
                category add Зарплата
                category add Бонус
                category add Еда
                category add Развлечения
                category add "Коммунальные услуги"
                category add Такси
                income Зарплата 20000 --date 2026-11-01
                income Зарплата 40000 --date 2026-11-15
                income Бонус 3000 --date 2026-11-30
                budget set Еда 4000
                budget set Развлечения 3000
                budget set "Коммунальные услуги" 2500
                expense Еда 300
                expense Еда 500
                expense Развлечения 3000
                expense "Коммунальные услуги" 3000
                expense Такси 1500
                exit
                """);
        assertFalse(setup.contains("Ошибка"), setup);
        assertTrue(setup.contains("исчерпан"), setup);
        assertTrue(setup.contains("превышен"), setup);

        Path report = temporary.resolve("Отчёт за ноябрь.txt");
        String output = run("""
                login ALISA
                example-password
                stats
                report "%s" --category "КОММУНАЛЬНЫЕ УСЛУГИ" --category Бонус --from 2026-11-30 --to 2026-11-30
                exit
                """.formatted(report));
        assertFalse(output.contains("Ошибка"), output);
        assertTrue(output.contains("Общий доход: 63000.00"), output);
        assertTrue(output.contains("Общие расходы: 8300.00"), output);
        assertTrue(output.contains("Баланс по отчёту: 54700.00"), output);
        assertTrue(output.contains("3200.00"), output);
        assertTrue(output.contains("-500.00"), output);
        String file = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(file.contains("Общий доход: 3000.00"), file);
        assertTrue(file.contains("Общие расходы: 3000.00"), file);
        assertFalse(file.contains("Еда"), file);
    }

    @Test
    void savesBothTransferLegsAndKeepsUsersIsolated() throws IOException {
        String output = run("""
                register alisa
                alisa-password
                register boris
                boris-password
                login alisa
                alisa-password
                category add Зарплата
                income Зарплата 50
                transfer nobody 5
                transfer boris 51
                transfer boris 25 --note "на билеты"
                stats
                """);
        assertTrue(output.contains("Перевод выполнен."), output);
        assertTrue(output.contains("Общие расходы: 25.00"), output);
        assertTrue(output.contains("Работа завершена."), output);
        assertEquals(2, output.lines().filter(line -> line.contains("Ошибка:")).count(), output);

        String recipient = run("""
                login boris
                alisa-password
                stats
                login boris
                boris-password
                stats
                history
                exit
                """);
        assertEquals(2, recipient.lines().filter(line -> line.contains("Ошибка:")).count(), recipient);
        assertTrue(recipient.contains("Общий доход: 25.00"), recipient);
        assertTrue(recipient.contains("Общие расходы: 0.00"), recipient);
        assertTrue(recipient.contains("на билеты") && recipient.contains("alisa"), recipient);
        assertFalse(recipient.contains("Зарплата"), recipient);
    }

    @Test
    void roundTripsCsvValidatesFirstAndRestoresOnlyCurrentWallet() throws IOException {
        Path snapshot = temporary.resolve("Снимок кошелька.csv");
        Path malformed = temporary.resolve("Повреждённый.csv");
        Files.writeString(malformed, "неподдерживаемый формат");
        String output = run("""
                register alisa
                alisa-password
                register boris
                boris-password
                login alisa
                alisa-password
                category add "Кафе ""Уют"", центр"
                income "Кафе ""Уют"", центр" 10,50
                export "%s"
                income "Кафе ""Уют"", центр" 1
                import "%s" --replace
                stats
                logout
                login boris
                boris-password
                import "%s" --replace
                expense "Кафе ""Уют"", центр" 3,25
                exit
                """.formatted(snapshot, malformed, snapshot));
        assertTrue(output.contains("Ошибка работы с файлом:"), output);
        assertTrue(output.contains("Общий доход: 11.50"), output);
        assertTrue(output.contains("Снимок загружен в текущий кошелёк."), output);
        assertFalse(Files.readString(snapshot).contains("alisa-password"));

        String reopened = run("""
                login alisa
                alisa-password
                stats
                logout
                login boris
                boris-password
                stats
                exit
                """);
        assertFalse(reopened.contains("Ошибка"), reopened);
        assertTrue(reopened.contains("Общий доход: 11.50"), reopened);
        assertTrue(reopened.contains("Общий доход: 10.50"), reopened);
        assertTrue(reopened.contains("Общие расходы: 3.25"), reopened);
        assertTrue(reopened.contains("Кафе \"Уют\", центр"), reopened);
    }

    @Test
    void rejectsBadCommandsAndKeepsAcceptingInput() throws IOException {
        String output = run("""
                help
                logout
                register alisa
                alisa-password
                login alisa
                alisa-password
                category add ""
                category add "еда
                category add Еда
                expense Еда -1
                expense Еда 1.001
                expense Еда 10 --date 2026-02-30
                stats --category Неизвестная
                stats --from 2026-12-01 --to 2026-11-30
                expense Еда 10 --date
                stats --category Еда --from 2026-11-29
                exit unexpected
                history
                exit
                """);
        assertTrue(output.contains("Примеры"), output);
        assertTrue(output.contains("Вы ещё не вошли в аккаунт."), output);
        assertTrue(output.contains("Операций по заданным условиям нет."), output);
        assertTrue(output.contains("Формат команды: exit"), output);
        assertTrue(output.contains("История операций пуста."), output);
        assertTrue(output.contains("Работа завершена."), output);
        assertEquals(10, output.lines().filter(line -> line.contains("Ошибка:")).count(), output);
    }

    @Test
    void showsThresholdAndBalanceNotificationsDuringMutation() throws IOException {
        String output = run("""
                register alisa
                alisa-password
                login alisa
                alisa-password
                category add Еда
                budget set Еда 10
                income Еда 10
                expense Еда 8
                expense Еда 2
                expense Еда 1
                exit
                """);
        assertFalse(output.contains("Ошибка"), output);
        assertTrue(output.contains("80%"), output);
        assertTrue(output.contains("исчерпан"), output);
        assertTrue(output.contains("равен нулю"), output);
        assertTrue(output.contains("превышен"), output);
        assertTrue(output.contains("Расходы превысили доходы"), output);
    }

    @Test
    void reportAndSnapshotCannotOverwriteStateFiles() throws IOException {
        Path accounts = temporary.resolve("data").resolve("accounts.csv");
        Path wallets = temporary.resolve("data").resolve("wallets.csv");
        String output = run("""
                register alisa
                alisa-password
                login alisa
                alisa-password
                report "%s"
                export "%s"
                exit
                """.formatted(accounts, wallets));
        assertEquals(2, output.lines().filter(line -> line.contains("Ошибка работы с файлом:")).count(), output);
        assertFalse(Files.readString(accounts).contains("alisa-password"));
        assertTrue(run("""
                login alisa
                alisa-password
                stats
                exit
                """).contains("Кошелёк пользователя alisa открыт."));
    }

    private String run(String commands) throws IOException {
        Path dataDirectory = temporary.resolve("data");
        var service = new FinanceService(new FileAccountRepository(dataDirectory),
                new FileWalletRepository(dataDirectory), CLOCK);
        var input = new BufferedReader(new StringReader(commands));
        var output = new StringWriter();
        new FinanceCli(service, dataDirectory, input, new PrintWriter(output), null).run();
        return output.toString();
    }
}
