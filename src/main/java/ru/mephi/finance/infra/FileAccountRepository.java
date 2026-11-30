package ru.mephi.finance.infra;

import ru.mephi.finance.core.AccountRepository;
import ru.mephi.finance.core.Credential;
import ru.mephi.finance.core.FinanceInput;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class FileAccountRepository implements AccountRepository {
    private static final List<String> HEADER = List.of("accounts_v1", "login", "salt", "hash");
    private final Path path;

    public FileAccountRepository(Path directory) {
        path = directory.toAbsolutePath().resolve(FinanceFiles.ACCOUNTS_FILE);
    }

    @Override
    public Optional<Credential> find(String login) throws IOException {
        return Optional.ofNullable(load().get(login));
    }

    @Override
    public void create(String login, Credential credential) throws IOException {
        if (!FinanceInput.isCanonicalLogin(login)) {
            throw new IllegalArgumentException("Некорректный логин.");
        }
        Map<String, Credential> accounts = load();
        if (accounts.putIfAbsent(login, credential) != null) {
            throw new IllegalArgumentException("Пользователь с таким логином уже существует.");
        }
        StringBuilder output = new StringBuilder();
        Csv.append(output, HEADER.toArray(String[]::new));
        accounts.forEach((name, value) -> Csv.append(output, "account", name, value.salt(), value.hash()));
        Files.createDirectories(path.getParent());
        FinanceFiles.writeAtomic(path, output.toString());
    }

    private Map<String, Credential> load() throws IOException {
        Map<String, Credential> accounts = new LinkedHashMap<>();
        if (Files.notExists(path)) {
            return accounts;
        }
        List<List<String>> rows = Csv.read(path);
        if (rows.isEmpty() || !rows.get(0).equals(HEADER)) {
            throw new IOException("Неверный заголовок файла учётных записей: " + path);
        }
        for (int index = 1; index < rows.size(); index++) {
            List<String> row = rows.get(index);
            try {
                readAccount(row, accounts);
            } catch (IllegalArgumentException invalid) {
                throw new IOException("Некорректная учётная запись " + (index + 1)
                        + " в файле " + path + ". " + invalid.getMessage(), invalid);
            }
        }
        return accounts;
    }

    private static void readAccount(List<String> row, Map<String, Credential> accounts) {
        if (row.size() != HEADER.size() || !row.get(0).equals("account")) {
            throw new IllegalArgumentException("Неверный формат.");
        }
        String login = row.get(1);
        if (!FinanceInput.isCanonicalLogin(login)) {
            throw new IllegalArgumentException("Некорректный логин.");
        }
        Credential credential = new Credential(row.get(2), row.get(3));
        if (accounts.putIfAbsent(login, credential) != null) {
            throw new IllegalArgumentException("Повторяющийся логин.");
        }
    }
}
