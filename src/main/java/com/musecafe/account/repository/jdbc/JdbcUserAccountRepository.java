package com.musecafe.account.repository.jdbc;

import com.musecafe.account.model.AccountStatus;
import com.musecafe.account.model.CustomerProfile;
import com.musecafe.account.model.UserAccount;
import com.musecafe.account.repository.UserAccountRepository;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * JDBC implementation of {@link UserAccountRepository} (IC1; resolves PH-08 for accounts and PH-09).
 * Tables: USER_ACCOUNTS, CUSTOMER_PROFILES, ACCOUNT_ROLES (see schema.sql).
 * <p>
 * <b>Transactions.</b> Every statement runs through {@link TransactionalJdbcExecutor}, i.e. on the connection of the
 * caller's transaction, so service writes are all-or-nothing. Each find builds a fresh object from the stored state,
 * so a rolled-back change never survives in a later transaction (PH-11 for accounts).
 * <p>
 * <b>Locking.</b> Inside a caller's transaction, {@code findById}, {@code findByEmail} and {@code findByCustomerId}
 * lock the account row ({@code SELECT ... FOR UPDATE}) so that two concurrent read-modify-save sequences on the same
 * account are serialised instead of overwriting each other. {@link #countActiveByRole} meets the D2 F4 contract:
 * it first locks the matching account rows (in id order), then counts them with a separate statement, which sees
 * every change committed while it waited. If two transactions wait on each other, H2 aborts one of them with a
 * deadlock error, reported as a {@code PersistenceException} with {@code isConcurrencyConflict() == true}.
 * <p>
 * <b>Passwords.</b> Only the hash produced by the {@code PasswordHasher} is stored.
 */
public class JdbcUserAccountRepository implements UserAccountRepository {

    private static final String ACCOUNT_COLUMNS =
            "ID, EMAIL, PASSWORD_HASH, STATUS, LAST_LOGIN_AT, CREATED_AT, UPDATED_AT";
    private static final String PROFILE_COLUMNS =
            "ID, ACCOUNT_ID, FIRST_NAME, LAST_NAME, PHONE_NUMBER, CREATED_AT, UPDATED_AT";
    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    private final TransactionalJdbcExecutor jdbc;

    public JdbcUserAccountRepository(TransactionalJdbcExecutor jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    // ------------------------------------------------------------------ writes

    /**
     * Inserts a new account or updates the stored one, including its role set and customer profile, in one
     * transaction. Returns the same instance, whose state now equals the stored state.
     *
     * @throws ValidationException if another account already uses the e-mail address
     */
    @Override
    public UserAccount save(UserAccount account) {
        Objects.requireNonNull(account, "account");
        return jdbc.execute(connection -> {
            try {
                if (!updateAccountRow(connection, account)) {
                    insertAccountRow(connection, account);
                }
                replaceRoles(connection, account);
                Optional<CustomerProfile> profile = account.getCustomerProfile();
                if (profile.isPresent()) {
                    saveProfile(connection, account.getId(), profile.get());
                }
                return account;
            } catch (SQLException e) {
                if (SQLSTATE_UNIQUE_VIOLATION.equals(e.getSQLState()) && isEmailConstraint(e)) {
                    throw new ValidationException("An account with this e-mail already exists");
                }
                throw e;
            }
        });
    }

    private static boolean updateAccountRow(Connection connection, UserAccount account) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE USER_ACCOUNTS SET EMAIL = ?, PASSWORD_HASH = ?, STATUS = ?, LAST_LOGIN_AT = ?, UPDATED_AT = ? "
                        + "WHERE ID = ?")) {
            ps.setString(1, account.getEmail());
            ps.setString(2, account.getPasswordHashForPersistence());
            ps.setString(3, account.getStatus().name());
            ps.setObject(4, account.getLastLoginAt());
            ps.setObject(5, account.getUpdatedAt());
            ps.setObject(6, account.getId());
            return ps.executeUpdate() == 1;
        }
    }

    private static void insertAccountRow(Connection connection, UserAccount account) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO USER_ACCOUNTS (" + ACCOUNT_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, account.getId());
            ps.setString(2, account.getEmail());
            ps.setString(3, account.getPasswordHashForPersistence());
            ps.setString(4, account.getStatus().name());
            ps.setObject(5, account.getLastLoginAt());
            ps.setObject(6, account.getCreatedAt());
            ps.setObject(7, account.getUpdatedAt());
            ps.executeUpdate();
        }
    }

    private static void replaceRoles(Connection connection, UserAccount account) throws SQLException {
        try (PreparedStatement delete = connection.prepareStatement("DELETE FROM ACCOUNT_ROLES WHERE ACCOUNT_ID = ?")) {
            delete.setObject(1, account.getId());
            delete.executeUpdate();
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO ACCOUNT_ROLES (ACCOUNT_ID, ROLE_NAME) VALUES (?, ?)")) {
            for (Role role : account.getRoles()) {
                insert.setObject(1, account.getId());
                insert.setString(2, role.name());
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }

    private static void saveProfile(Connection connection, UUID accountId, CustomerProfile profile) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE CUSTOMER_PROFILES SET FIRST_NAME = ?, LAST_NAME = ?, PHONE_NUMBER = ?, UPDATED_AT = ? "
                        + "WHERE ID = ? AND ACCOUNT_ID = ?")) {
            update.setString(1, profile.getFirstName());
            update.setString(2, profile.getLastName());
            update.setString(3, profile.getPhoneNumber());
            update.setObject(4, profile.getUpdatedAt());
            update.setObject(5, profile.getId());
            update.setObject(6, accountId);
            if (update.executeUpdate() == 1) {
                return;
            }
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO CUSTOMER_PROFILES (" + PROFILE_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            insert.setObject(1, profile.getId());
            insert.setObject(2, accountId);
            insert.setString(3, profile.getFirstName());
            insert.setString(4, profile.getLastName());
            insert.setString(5, profile.getPhoneNumber());
            insert.setObject(6, profile.getCreatedAt());
            insert.setObject(7, profile.getUpdatedAt());
            insert.executeUpdate();
        }
    }

    private static boolean isEmailConstraint(SQLException e) {
        String message = e.getMessage();
        return message != null && message.toUpperCase().contains("UK_USER_ACCOUNTS_EMAIL");
    }

    // ------------------------------------------------------------------ reads

    @Override
    public Optional<UserAccount> findById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        boolean lock = jdbc.isTransactionActive();
        return jdbc.execute(connection -> loadAccount(connection, id, lock));
    }

    @Override
    public Optional<UserAccount> findByEmail(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }
        String normalised = email.trim().toLowerCase();
        boolean lock = jdbc.isTransactionActive();
        return jdbc.execute(connection -> {
            Optional<UUID> id = queryId(connection, "SELECT ID FROM USER_ACCOUNTS WHERE EMAIL = ?", normalised);
            return id.isPresent() ? loadAccount(connection, id.get(), lock) : Optional.<UserAccount>empty();
        });
    }

    @Override
    public Optional<UserAccount> findByCustomerId(UUID customerId) {
        if (customerId == null) {
            return Optional.empty();
        }
        boolean lock = jdbc.isTransactionActive();
        return jdbc.execute(connection -> {
            Optional<UUID> id = queryId(connection, "SELECT ACCOUNT_ID FROM CUSTOMER_PROFILES WHERE ID = ?", customerId);
            return id.isPresent() ? loadAccount(connection, id.get(), lock) : Optional.<UserAccount>empty();
        });
    }

    /** All accounts, oldest first. Roles and profiles are read with one query each (no N+1). */
    @Override
    public List<UserAccount> findAll() {
        return jdbc.execute(connection -> {
            Map<UUID, Set<Role>> roles = new HashMap<>();
            try (PreparedStatement ps = connection.prepareStatement("SELECT ACCOUNT_ID, ROLE_NAME FROM ACCOUNT_ROLES");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    roles.computeIfAbsent(rs.getObject(1, UUID.class), k -> EnumSet.noneOf(Role.class))
                            .add(Role.valueOf(rs.getString(2)));
                }
            }
            Map<UUID, CustomerProfile> profiles = new HashMap<>();
            try (PreparedStatement ps = connection.prepareStatement("SELECT " + PROFILE_COLUMNS + " FROM CUSTOMER_PROFILES");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    profiles.put(rs.getObject("ACCOUNT_ID", UUID.class), mapProfile(rs));
                }
            }
            Map<UUID, UserAccount> accounts = new LinkedHashMap<>();
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT " + ACCOUNT_COLUMNS + " FROM USER_ACCOUNTS ORDER BY CREATED_AT, ID");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID id = rs.getObject("ID", UUID.class);
                    UserAccount account = mapAccount(rs, roles.getOrDefault(id, Set.of()));
                    CustomerProfile profile = profiles.get(id);
                    if (profile != null) {
                        account.restoreCustomerProfile(profile);
                    }
                    accounts.put(id, account);
                }
            }
            return new ArrayList<>(accounts.values());
        });
    }

    @Override
    public boolean existsById(UUID id) {
        if (id == null) {
            return false;
        }
        return jdbc.execute(connection -> queryId(connection, "SELECT ID FROM USER_ACCOUNTS WHERE ID = ?", id).isPresent());
    }

    @Override
    public boolean existsByEmail(String email) {
        if (email == null || email.isBlank()) {
            return false;
        }
        String normalised = email.trim().toLowerCase();
        return jdbc.execute(connection ->
                queryId(connection, "SELECT ID FROM USER_ACCOUNTS WHERE EMAIL = ?", normalised).isPresent());
    }

    /**
     * D2 F4 contract: lock the ACTIVE accounts holding the role (in id order), then count them in a second statement.
     * A transaction that had to wait for a lock therefore counts the state committed by the transaction it waited
     * for, so two concurrent revocations or deactivations cannot both see the same count.
     */
    @Override
    public long countActiveByRole(Role role) {
        Objects.requireNonNull(role, "role");
        String matching = "FROM USER_ACCOUNTS WHERE STATUS = 'ACTIVE' "
                + "AND ID IN (SELECT ACCOUNT_ID FROM ACCOUNT_ROLES WHERE ROLE_NAME = ?)";
        return jdbc.execute(connection -> {
            try (PreparedStatement lock = connection.prepareStatement("SELECT ID " + matching + " ORDER BY ID FOR UPDATE")) {
                lock.setString(1, role.name());
                try (ResultSet rs = lock.executeQuery()) {
                    while (rs.next()) {
                        // Iterating acquires the row locks.
                    }
                }
            }
            try (PreparedStatement count = connection.prepareStatement("SELECT COUNT(*) " + matching)) {
                count.setString(1, role.name());
                try (ResultSet rs = count.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    // ------------------------------------------------------------------ mapping

    private static Optional<UserAccount> loadAccount(Connection connection, UUID id, boolean lock) throws SQLException {
        UserAccount account;
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT " + ACCOUNT_COLUMNS + " FROM USER_ACCOUNTS WHERE ID = ?" + (lock ? " FOR UPDATE" : ""))) {
            ps.setObject(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                account = mapAccount(rs, loadRoles(connection, id));
            }
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT " + PROFILE_COLUMNS + " FROM CUSTOMER_PROFILES WHERE ACCOUNT_ID = ?")) {
            ps.setObject(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    account.restoreCustomerProfile(mapProfile(rs));
                }
            }
        }
        return Optional.of(account);
    }

    private static Set<Role> loadRoles(Connection connection, UUID accountId) throws SQLException {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        try (PreparedStatement ps = connection.prepareStatement("SELECT ROLE_NAME FROM ACCOUNT_ROLES WHERE ACCOUNT_ID = ?")) {
            ps.setObject(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    roles.add(Role.valueOf(rs.getString(1)));
                }
            }
        }
        return roles;
    }

    private static UserAccount mapAccount(ResultSet rs, Set<Role> roles) throws SQLException {
        return new UserAccount(
                rs.getObject("ID", UUID.class),
                rs.getString("EMAIL"),
                rs.getString("PASSWORD_HASH"),
                roles,
                AccountStatus.valueOf(rs.getString("STATUS")),
                rs.getObject("LAST_LOGIN_AT", LocalDateTime.class),
                rs.getObject("CREATED_AT", LocalDateTime.class),
                rs.getObject("UPDATED_AT", LocalDateTime.class));
    }

    private static CustomerProfile mapProfile(ResultSet rs) throws SQLException {
        return new CustomerProfile(
                rs.getObject("ID", UUID.class),
                rs.getString("FIRST_NAME"),
                rs.getString("LAST_NAME"),
                rs.getString("PHONE_NUMBER"),
                rs.getObject("CREATED_AT", LocalDateTime.class),
                rs.getObject("UPDATED_AT", LocalDateTime.class));
    }

    private static Optional<UUID> queryId(Connection connection, String sql, Object parameter) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setObject(1, parameter);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getObject(1, UUID.class)) : Optional.empty();
            }
        }
    }
}
