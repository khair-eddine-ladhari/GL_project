import config.DatabaseMigrator;
import dao.DoctorDAO;
import dao.UserDAO;
import security.AuthService;
import security.PasswordHasher;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Authentication integration checks against a uniquely named disposable database. */
public final class AuthServiceTest {

    private static final String DATABASE_PREFIX = "haven_test_auth_";
    private static final String HOST_PORT = env("AUTH_TEST_MYSQL_HOST_PORT", "127.0.0.1:3307");
    private static final String USER = env("DB_USER", "root");
    private static final String PASSWORD = env("DB_PASSWORD", "");
    private static final String DATABASE = DATABASE_PREFIX + UUID.randomUUID().toString().replace("-", "");
    private static final String ADMIN_EMAIL = "auth-admin@haven.test";
    private static final String ADMIN_PASSWORD = "AuthTest" + UUID.randomUUID().toString().replace("-", "") + "9";
    private static final Map<String, String> ORIGINAL_PROPERTIES = new LinkedHashMap<>();

    private static int failures;
    private static int clientSequence;

    private AuthServiceTest() {
    }

    public static void main(String[] args) throws Exception {
        for (String key : new String[] { "DB_URL", "ADMIN_EMAIL", "ADMIN_PASSWORD" }) {
            String value = System.getenv(key);
            if (value != null && !value.isBlank()) {
                throw new IllegalStateException("Refusing to run with a " + key + " environment override.");
            }
        }
        if (!HOST_PORT.matches("[A-Za-z0-9.-]+:[0-9]{1,5}")) {
            throw new IllegalArgumentException("AUTH_TEST_MYSQL_HOST_PORT must be host:port.");
        }

        boolean databaseCreated = false;
        try {
            createDatabase();
            databaseCreated = true;
            configureDatabase();
            migrate();
            verifyAuthenticationCases();
            verifyDoctorAuthentication();
        } finally {
            try {
                if (databaseCreated) dropDatabase();
            } finally {
                restoreProperties();
            }
        }

        System.out.println(failures == 0
            ? "AuthServiceTest: all checks passed"
            : "AuthServiceTest: " + failures + " check(s) failed");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void verifyAuthenticationCases() throws Exception {
        assertLogin("  " + ADMIN_EMAIL.toUpperCase(java.util.Locale.ROOT) + "  ", ADMIN_PASSWORD, "admin",
            "correct administrator credentials and lowercase role are accepted");
        assertStatus(ADMIN_EMAIL, "Incorrect" + ADMIN_PASSWORD, "ADMIN", 401,
            "incorrect password is rejected");
        assertStatus("missing-auth-admin@haven.test", ADMIN_PASSWORD, "ADMIN", 401,
            "incorrect email is rejected");

        setActive(ADMIN_EMAIL, false);
        assertStatus(ADMIN_EMAIL, ADMIN_PASSWORD, "ADMIN", 403,
            "inactive administrator is rejected");
        setActive(ADMIN_EMAIL, true);

        assertStatus(ADMIN_EMAIL, ADMIN_PASSWORD, "DOCTOR", 403,
            "administrator login with the doctor role is rejected");

        String spacedEmail = "spaced-auth-admin@haven.test";
        String spacedPassword = "  " + ADMIN_PASSWORD + "  ";
        new UserDAO().create(spacedEmail, PasswordHasher.hash(spacedPassword), "ADMIN",
            "Whitespace Test Administrator", null);
        assertLogin(spacedEmail, spacedPassword, "ADMIN",
            "legitimate leading and trailing password characters are accepted");
        assertStatus(spacedEmail, spacedPassword.strip(), "ADMIN", 401,
            "leading and trailing password characters are significant");
    }

    private static void verifyDoctorAuthentication() throws Exception {
        String email = "auth-doctor@haven.test";
        String password = "DoctorTest" + UUID.randomUUID().toString().replace("-", "") + "9";
        long userId = new UserDAO().create(email, PasswordHasher.hash(password), "DOCTOR",
            "Authentication Test Doctor", null);
        long doctorId = new DoctorDAO().create(userId, "Authentication", "Doctor", "General Medicine",
            null, null, "active");

        AuthService.LoginResult result;
        try {
            result = AuthService.login(email, password, "doctor", nextClientKey());
        } catch (AuthService.AuthException e) {
            check(false, "valid doctor credentials and lowercase role are accepted (status "
                + e.getStatus() + ")");
            return;
        }

        try {
            check("DOCTOR".equals(result.user().getRole()), "doctor login returns the doctor role");
            check(result.doctorId() != null && result.doctorId() == doctorId,
                "doctor login resolves the linked doctor profile");
            check(AuthService.authenticate(result.token()) != null,
                "doctor session remains valid after creation");
        } finally {
            AuthService.logout(result.token());
        }
        check(AuthService.authenticate(result.token()) == null, "doctor logout revokes the session");

        assertStatus(email, "Wrong" + password, "DOCTOR", 401,
            "incorrect doctor password is rejected");
        assertStatus(email, password, "ADMIN", 403,
            "doctor cannot sign in using the administrator role");
    }

    private static void assertLogin(String email, String password, String role, String label)
            throws Exception {
        AuthService.LoginResult result;
        try {
            result = AuthService.login(email, password, role, nextClientKey());
        } catch (AuthService.AuthException e) {
            check(false, label + " (unexpected status " + e.getStatus() + ")");
            return;
        }

        try {
            check("ADMIN".equals(result.user().getRole()), label + " (wrong account role)");
            check(email.strip().equalsIgnoreCase(result.user().getEmail()), label + " (wrong account)");
        } finally {
            AuthService.logout(result.token());
        }
    }

    private static void assertStatus(String email, String password, String role, int expected, String label)
            throws SQLException {
        try {
            AuthService.login(email, password, role, nextClientKey());
            check(false, label + " (login unexpectedly succeeded)");
        } catch (AuthService.AuthException e) {
            check(e.getStatus() == expected, label + " (status " + e.getStatus() + ")");
        }
    }

    private static void setActive(String email, boolean active) throws SQLException {
        try (Connection con = openDatabase();
             PreparedStatement st = con.prepareStatement("UPDATE users SET active = ? WHERE email = ?")) {
            st.setBoolean(1, active);
            st.setString(2, email);
            st.executeUpdate();
        }
    }

    private static String nextClientKey() {
        return "auth-service-test-" + (++clientSequence);
    }

    private static void createDatabase() throws SQLException {
        String sql = "CREATE DATABASE `" + DATABASE + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci";
        try (Connection con = DriverManager.getConnection(serverUrl(), USER, PASSWORD);
             Statement st = con.createStatement()) {
            st.executeUpdate(sql);
        }
    }

    private static void dropDatabase() throws SQLException {
        if (!DATABASE.startsWith(DATABASE_PREFIX)
            || !DATABASE.substring(DATABASE_PREFIX.length()).matches("[a-f0-9]{32}")) {
            throw new IllegalStateException("Refusing to drop an unexpected database name.");
        }
        try (Connection con = DriverManager.getConnection(serverUrl(), USER, PASSWORD);
             Statement st = con.createStatement()) {
            st.executeUpdate("DROP DATABASE `" + DATABASE + "`");
        }
    }

    private static void configureDatabase() {
        setProperty("DB_URL", "jdbc:mysql://" + HOST_PORT + "/" + DATABASE
            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        setProperty("DB_USER", USER);
        setProperty("DB_PASSWORD", PASSWORD);
        setProperty("ADMIN_EMAIL", ADMIN_EMAIL);
        setProperty("ADMIN_PASSWORD", ADMIN_PASSWORD);
    }

    private static void migrate() throws SQLException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        DatabaseMigrator.migrate(new PrintStream(output, true, StandardCharsets.UTF_8));
    }

    private static Connection openDatabase() throws SQLException {
        return DriverManager.getConnection("jdbc:mysql://" + HOST_PORT + "/" + DATABASE
            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC", USER, PASSWORD);
    }

    private static String serverUrl() {
        return "jdbc:mysql://" + HOST_PORT
            + "/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    }

    private static void setProperty(String key, String value) {
        ORIGINAL_PROPERTIES.putIfAbsent(key, System.getProperty(key));
        System.setProperty(key, value);
    }

    private static void restoreProperties() {
        for (Map.Entry<String, String> entry : ORIGINAL_PROPERTIES.entrySet()) {
            if (entry.getValue() == null) System.clearProperty(entry.getKey());
            else System.setProperty(entry.getKey(), entry.getValue());
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void check(boolean condition, String label) {
        if (!condition) {
            failures++;
            System.out.println("FAILED: " + label);
        }
    }
}
