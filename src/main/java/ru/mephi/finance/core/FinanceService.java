package ru.mephi.finance.core;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class FinanceService {
    private static final String TRANSFERS = "Переводы";
    private static final BigDecimal BUDGET_WARNING_RATIO = new BigDecimal("0.80");

    private final AccountRepository accounts;
    private final WalletRepository walletRepository;
    private final Clock clock;
    private Map<String, WalletSnapshot> inactiveWallets = Map.of();
    private String login;
    private Wallet activeWallet;

    public FinanceService(AccountRepository accounts, WalletRepository wallets, Clock clock) {
        this.accounts = Objects.requireNonNull(accounts);
        this.walletRepository = Objects.requireNonNull(wallets);
        this.clock = Objects.requireNonNull(clock);
    }

    public void register(String login, String password) throws IOException {
        String name = FinanceInput.login(login);
        if (accounts.find(name).isPresent()) {
            throw new FinanceException("Этот логин уже занят.");
        }
        accounts.create(name, Passwords.create(password));
    }

    public void login(String login, String password) throws IOException {
        if (this.login != null) {
            throw new FinanceException("Выйдите из текущего аккаунта перед новым входом.");
        }
        String name = FinanceInput.login(login);
        Optional<Credential> credential = accounts.find(name);
        if (credential.isEmpty() || !Passwords.matches(password, credential.orElseThrow())) {
            throw new FinanceException("Неверный логин или пароль.");
        }

        Map<String, WalletSnapshot> loaded = new LinkedHashMap<>(walletRepository.load());
        WalletSnapshot snapshot = loaded.remove(name);
        Wallet wallet = new Wallet(snapshot == null ? WalletSnapshot.empty() : snapshot);
        inactiveWallets = loaded;
        activeWallet = wallet;
        this.login = name;
    }

    public void logout() throws IOException {
        if (login == null) {
            throw new FinanceException("Вы ещё не вошли в аккаунт.");
        }
        save();
        activeWallet = null;
        inactiveWallets = Map.of();
        login = null;
    }

    public void save() throws IOException {
        if (login == null) {
            return;
        }
        Map<String, WalletSnapshot> wallets = new LinkedHashMap<>(inactiveWallets);
        wallets.put(login, activeWallet.snapshot());
        walletRepository.save(Map.copyOf(wallets));
    }

    public String currentLogin() {
        return login;
    }

    public WalletSnapshot snapshot() {
        return wallet().snapshot();
    }

    public List<String> importSnapshot(WalletSnapshot snapshot) {
        wallet();
        if (snapshot == null) {
            throw new FinanceException("Выберите снимок кошелька для импорта.");
        }
        Wallet imported = new Wallet(snapshot);
        Report report = imported.report(List.of(), null, null);
        List<String> warnings = new ArrayList<>();
        for (CategorySummary category : report.categories()) {
            addBudgetWarning(category, warnings);
        }
        if (report.operationCount() > 0) {
            addBalanceWarning(report.balance(), warnings);
        }
        activeWallet = imported;
        return List.copyOf(warnings);
    }

    public void createCategory(String name) {
        wallet().createCategory(name);
    }

    public void renameCategory(String oldName, String newName) {
        wallet().renameCategory(oldName, newName);
    }

    public void deleteCategory(String name) {
        wallet().deleteCategory(name);
    }

    public List<String> setBudget(String name, BigDecimal limit) {
        Wallet wallet = wallet();
        wallet.setBudget(name, limit);
        List<String> warnings = new ArrayList<>();
        addBudgetWarning(summary(wallet, name), warnings);
        return List.copyOf(warnings);
    }

    public void clearBudget(String name) {
        wallet().clearBudget(name);
    }

    public List<String> add(Kind kind, String category, BigDecimal amount, LocalDate date, String note) {
        Wallet wallet = wallet();
        LocalDate transactionDate = date == null ? LocalDate.now(clock) : date;
        Transaction transaction = new Transaction(kind, wallet.category(category), amount, transactionDate, note);
        wallet.add(transaction);
        return warnings(wallet, transaction);
    }

    public List<String> transfer(String login, BigDecimal amount, String note) throws IOException {
        Wallet sender = wallet();
        String recipient = FinanceInput.login(login);
        if (this.login.equals(recipient)) {
            throw new FinanceException("Для перевода нужен другой пользователь.");
        }
        if (accounts.find(recipient).isEmpty()) {
            throw new FinanceException("Пользователь «" + recipient + "» не найден.");
        }
        BigDecimal value = FinanceInput.money(amount, false);
        if (sender.balance().compareTo(value) < 0) {
            throw new FinanceException("Недостаточно средств для перевода.");
        }
        String comment = FinanceInput.note(note);
        if (comment.length() > 200) {
            throw new FinanceException("В примечании к переводу допустимо до 200 символов.");
        }

        Wallet receiver = new Wallet(inactiveWallets.getOrDefault(recipient, WalletSnapshot.empty()));
        LocalDate date = LocalDate.now(clock);
        Transaction expense = new Transaction(Kind.EXPENSE, sender.nameOrDefault(TRANSFERS), value, date,
                transferNote("Кому", recipient, comment));
        Transaction income = new Transaction(Kind.INCOME, receiver.nameOrDefault(TRANSFERS), value, date,
                transferNote("От кого", this.login, comment));

        receiver.addCategoryIfMissing(income.category());
        receiver.add(income);
        WalletSnapshot received = receiver.snapshot();
        sender.addCategoryIfMissing(expense.category());
        sender.add(expense);
        inactiveWallets.put(recipient, received);
        return warnings(sender, expense);
    }

    public Report report(List<String> categories, LocalDate from, LocalDate to) {
        Wallet wallet = wallet();
        if (categories == null) {
            throw new FinanceException("Передайте список категорий для отчёта.");
        }
        return wallet.report(categories, from, to);
    }

    public List<Transaction> history() {
        return wallet().history();
    }

    private Wallet wallet() {
        if (activeWallet == null) {
            throw new FinanceException("Войдите в аккаунт для работы с кошельком.");
        }
        return activeWallet;
    }

    private static String transferNote(String direction, String login, String comment) {
        String counterparty = direction + ": " + login;
        return comment.isBlank() ? counterparty : counterparty + ". " + comment;
    }

    private static List<String> warnings(Wallet wallet, Transaction transaction) {
        List<String> warnings = new ArrayList<>();
        if (transaction.kind() == Kind.EXPENSE) {
            addBudgetWarning(summary(wallet, transaction.category()), warnings);
        }
        addBalanceWarning(wallet.balance(), warnings);
        return List.copyOf(warnings);
    }

    private static CategorySummary summary(Wallet wallet, String name) {
        return wallet.report(List.of(name), null, null).categories().get(0);
    }

    private static void addBudgetWarning(CategorySummary category, List<String> warnings) {
        if (category.budget() == null || category.expense().signum() == 0) {
            return;
        }
        String name = "«" + category.name() + "»";
        int remaining = category.remaining().signum();
        if (remaining < 0) {
            warnings.add("Бюджет категории " + name + " превышен на " + category.remaining().negate().toPlainString() + ".");
        } else if (remaining == 0) {
            warnings.add("Бюджет категории " + name + " исчерпан.");
        } else if (category.expense().compareTo(category.budget().multiply(BUDGET_WARNING_RATIO)) >= 0) {
            warnings.add("Израсходовано не менее 80% бюджета категории " + name + ". Остаток: " + category.remaining().toPlainString() + ".");
        }
    }

    private static void addBalanceWarning(BigDecimal balance, List<String> warnings) {
        if (balance.signum() < 0) {
            warnings.add("Расходы превысили доходы на " + balance.negate().toPlainString() + ".");
        } else if (balance.signum() == 0) {
            warnings.add("Баланс кошелька равен нулю.");
        }
    }
}
