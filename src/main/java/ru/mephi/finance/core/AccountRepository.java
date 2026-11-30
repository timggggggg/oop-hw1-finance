package ru.mephi.finance.core;

import java.io.IOException;
import java.util.Optional;

public interface AccountRepository {
    Optional<Credential> find(String login) throws IOException;

    /** Creates an account with a unique normalized login. */
    void create(String login, Credential credential) throws IOException;
}
