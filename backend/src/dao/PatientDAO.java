package dao;

import config.DatabaseConnection;
import model.Patient;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class PatientDAO {

    public static final int MAX_ACTIVE_PATIENTS_PER_DOCTOR = 30;
    public static final class EmailAlreadyInUseException extends SQLException {
        private static final long serialVersionUID = 1L;

        public EmailAlreadyInUseException() {
            super("That email is already used by another patient. Enter a unique email address.", "23000");
        }
    }

    private static final String COLUMNS =
        "p.id, p.first_name, p.last_name, p.birth_date, p.email, p.gender, p.phone, p.address";
    private static final String INSERT =
        "INSERT INTO patients (first_name, last_name, birth_date, email, gender, phone, address) VALUES (?, ?, ?, ?, ?, ?, ?)";

    /** Patients assigned to a doctor, newest first. */
    public List<Patient> getPatientsByDoctor(long doctorId, String query) throws SQLException {
        StringBuilder sql = new StringBuilder("""
            SELECT DISTINCT
            """).append(COLUMNS).append("""
             FROM patients p
            JOIN doctor_patients dp ON p.id = dp.patient_id
            WHERE dp.doctor_id = ?
            """);
        List<Object> args = new ArrayList<>();
        args.add(doctorId);
        if (query != null && !query.isBlank()) {
            sql.append(" AND (p.first_name LIKE ? OR p.last_name LIKE ? OR p.phone LIKE ? OR p.email LIKE ?)");
            String like = "%" + query.strip() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        sql.append(" ORDER BY p.last_name, p.first_name");

        List<Patient> patients = new ArrayList<>();
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(sql.toString())) {
            for (int i = 0; i < args.size(); i++) st.setObject(i + 1, args.get(i));
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) patients.add(map(rs));
            }
        }
        return patients;
    }

    public Patient getPatientById(long doctorId, long patientId) throws SQLException {
        String sql = "SELECT " + COLUMNS + """
             FROM patients p
            JOIN doctor_patients dp ON p.id = dp.patient_id
            WHERE dp.doctor_id = ? AND p.id = ?
            """;
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(sql)) {
            st.setLong(1, doctorId);
            st.setLong(2, patientId);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /**
     * Permanently deletes a patient and all associated clinical records.
     *
     * @return false when the patient is not assigned to the requesting doctor.
     */
    public boolean deleteForDoctor(long doctorId, long patientId) throws SQLException {
        try (Connection con = DatabaseConnection.getConnection()) {
            con.setAutoCommit(false);
            try {
                try (PreparedStatement patientLock = con.prepareStatement(
                        "SELECT id FROM patients WHERE id = ? FOR UPDATE")) {
                    patientLock.setLong(1, patientId);
                    try (ResultSet rs = patientLock.executeQuery()) {
                        if (!rs.next()) {
                            con.rollback();
                            return false;
                        }
                    }
                }
                if (!isAssigned(con, doctorId, patientId)) {
                    con.rollback();
                    return false;
                }

                try (PreparedStatement st = con.prepareStatement(
                        "DELETE FROM consultations WHERE patient_id = ?")) {
                    st.setLong(1, patientId);
                    st.executeUpdate();
                }
                try (PreparedStatement st = con.prepareStatement(
                        "DELETE FROM appointments WHERE patient_id = ?")) {
                    st.setLong(1, patientId);
                    st.executeUpdate();
                }
                try (PreparedStatement st = con.prepareStatement(
                        "DELETE FROM doctor_patients WHERE patient_id = ?")) {
                    st.setLong(1, patientId);
                    st.executeUpdate();
                }
                try (PreparedStatement st = con.prepareStatement(
                        "DELETE FROM patients WHERE id = ?")) {
                    st.setLong(1, patientId);
                    if (st.executeUpdate() != 1) {
                        throw new SQLException("Patient disappeared during deletion.");
                    }
                }
                con.commit();
                return true;
            } catch (SQLException | RuntimeException e) {
                con.rollback();
                throw e;
            } finally {
                con.setAutoCommit(true);
            }
        }
    }

    public Patient findById(long patientId) throws SQLException {
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement("SELECT " + COLUMNS + " FROM patients p WHERE p.id = ?")) {
            st.setLong(1, patientId);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /** Every patient for the administrator, with their assigned doctors and visit counts. */
    public List<Map<String, Object>> listAll(String query) throws SQLException {
        StringBuilder sql = new StringBuilder("""
            SELECT p.id, p.first_name, p.last_name, p.birth_date, p.email, p.gender, p.phone, p.address,
                   (SELECT COUNT(*) FROM appointments a WHERE a.patient_id = p.id) AS appointments,
                   (SELECT COUNT(*) FROM consultations c
                     WHERE c.patient_id = p.id) AS consultations,
                   (SELECT GROUP_CONCAT(CONCAT('Dr. ', d.first_name, ' ', d.last_name) ORDER BY d.last_name SEPARATOR ', ')
                      FROM doctor_patients dp JOIN doctors d ON d.id = dp.doctor_id
                     WHERE dp.patient_id = p.id) AS doctors
            FROM patients p
            WHERE 1 = 1
            """);
        List<Object> args = new ArrayList<>();
        if (query != null && !query.isBlank()) {
            sql.append(" AND (p.first_name LIKE ? OR p.last_name LIKE ? OR p.phone LIKE ? OR p.email LIKE ? OR p.address LIKE ?)");
            String like = "%" + query.strip() + "%";
            for (int i = 0; i < 5; i++) args.add(like);
        }
        sql.append(" ORDER BY p.last_name, p.first_name");

        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(sql.toString())) {
            for (int i = 0; i < args.size(); i++) st.setObject(i + 1, args.get(i));
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getInt("id"));
                    m.put("firstName", rs.getString("first_name"));
                    m.put("lastName", rs.getString("last_name"));
                    m.put("name", rs.getString("first_name") + " " + rs.getString("last_name"));
                    m.put("hhId", String.format("HH-%06d", rs.getInt("id")));
                    Date birth = rs.getDate("birth_date");
                    m.put("birthDate", birth == null ? null : birth.toLocalDate().toString());
                    m.put("gender", rs.getString("gender"));
                    m.put("email", rs.getString("email"));
                    m.put("phone", rs.getString("phone"));
                    m.put("address", rs.getString("address"));
                    m.put("appointments", rs.getLong("appointments"));
                    m.put("consultations", rs.getLong("consultations"));
                    m.put("doctors", rs.getString("doctors"));
                    rows.add(m);
                }
            }
        }
        return rows;
    }

    public long create(String firstName, String lastName, LocalDate birthDate, String gender,
                       String phone, String address) throws SQLException {
        return create(firstName, lastName, birthDate, gender, phone, address, null);
    }

    public long create(String firstName, String lastName, LocalDate birthDate, String gender,
                       String phone, String address, String email) throws SQLException {
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(INSERT, Statement.RETURN_GENERATED_KEYS)) {
            bindPatient(st, firstName, lastName, birthDate, gender, phone, address, email);
            st.executeUpdate();
            try (ResultSet keys = st.getGeneratedKeys()) {
                if (keys.next()) return keys.getLong(1);
            }
        }
        throw new SQLException("Could not read the new patient id");
    }

    /**
     * Creates the patient and, when a doctor is supplied, the assignment in one
     * transaction. Validation happens before the transaction, so a failed assignment
     * never leaves an unassigned patient behind.
     *
     * @return -1 when the doctor does not exist or is deactivated; nothing is stored.
     */
    public long createWithDoctor(String firstName, String lastName, LocalDate birthDate, String gender,
                                 String phone, String address, Long doctorId) throws SQLException {
        return createWithDoctor(firstName, lastName, birthDate, gender, phone, address, null, doctorId);
    }

    public long createWithDoctor(String firstName, String lastName, LocalDate birthDate, String gender,
                                 String phone, String address, String email, Long doctorId) throws SQLException {
        try (Connection con = DatabaseConnection.getConnection()) {
            con.setAutoCommit(false);
            try {
                if (doctorId != null) {
                    try (PreparedStatement check = con.prepareStatement(
                            "SELECT status FROM doctors WHERE id = ? FOR UPDATE")) {
                        check.setLong(1, doctorId);
                        try (ResultSet rs = check.executeQuery()) {
                            if (!rs.next() || "inactive".equals(rs.getString("status"))) {
                                con.rollback();
                                return -1;
                            }
                        }
                    }
                    if (assignedPatientCount(con, doctorId) >= MAX_ACTIVE_PATIENTS_PER_DOCTOR) {
                        Long duplicateId = findDuplicate(con, firstName, lastName, birthDate, phone, email);
                        if (duplicateId == null) {
                            con.rollback();
                            return -2;
                        }
                        if (isAssigned(con, doctorId, duplicateId)) {
                            con.commit();
                            return duplicateId;
                        }
                        con.rollback();
                        return -2;
                    }
                }

                Long duplicateId = findDuplicate(con, firstName, lastName, birthDate, phone, email);
                long patientId;
                if (duplicateId != null) {
                    patientId = duplicateId;
                } else {
                    patientId = insert(con, firstName, lastName, birthDate, gender, phone, address, email);
                }

                if (doctorId != null) {
                    if (!isAssigned(con, doctorId, patientId)) {
                        try (PreparedStatement st = con.prepareStatement(
                                "INSERT INTO doctor_patients (doctor_id, patient_id) VALUES (?, ?)")) {
                            st.setLong(1, doctorId);
                            st.setLong(2, patientId);
                            st.executeUpdate();
                        }
                    }
                }
                con.commit();
                return patientId;
            } catch (SQLException | RuntimeException e) {
                con.rollback();
                throw e;
            } finally {
                con.setAutoCommit(true);
            }
        }
    }

    public void update(long id, String firstName, String lastName, LocalDate birthDate, String gender,
                       String phone, String address) throws SQLException {
        update(id, firstName, lastName, birthDate, gender, phone, address, null);
    }

    public void update(long id, String firstName, String lastName, LocalDate birthDate, String gender,
                       String phone, String address, String email) throws SQLException {
        String sql = """
            UPDATE patients SET first_name = ?, last_name = ?, birth_date = ?, email = ?, gender = ?, phone = ?, address = ?
            WHERE id = ?
            """;
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(sql)) {
            st.setString(1, firstName);
            st.setString(2, lastName);
            st.setDate(3, Date.valueOf(birthDate));
            st.setString(4, email);
            st.setString(5, gender);
            st.setString(6, phone);
            st.setString(7, address);
            st.setLong(8, id);
            st.executeUpdate();
        }
    }

    /** Gives the patient to a doctor (adds a doctor_patients row when missing). */
    public boolean assignDoctor(long patientId, long doctorId) throws SQLException {
        try (Connection con = DatabaseConnection.getConnection()) {
            con.setAutoCommit(false);
            try {
                if (!doctorIsActive(con, doctorId)) {
                    con.rollback();
                    return false;
                }
                if (isAssigned(con, doctorId, patientId)) {
                    con.commit();
                    return true;
                }
                if (assignedPatientCount(con, doctorId) >= MAX_ACTIVE_PATIENTS_PER_DOCTOR) {
                    con.rollback();
                    return false;
                }
                assign(con, doctorId, patientId);
                con.commit();
                return true;
            } catch (SQLException | RuntimeException e) {
                con.rollback();
                throw e;
            } finally {
                con.setAutoCommit(true);
            }
        }
    }

    public long count() throws SQLException {
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement("SELECT COUNT(*) FROM patients");
             ResultSet rs = st.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    private Patient map(ResultSet rs) throws SQLException {
        Date birth = rs.getDate("birth_date");
        return new Patient(
            rs.getInt("id"),
            rs.getString("first_name"),
            rs.getString("last_name"),
            birth == null ? null : birth.toLocalDate(),
            rs.getString("gender"),
            rs.getString("phone"),
            rs.getString("address"),
            rs.getString("email")
        );
    }

    static Long findDuplicate(Connection con, String firstName, String lastName, LocalDate birthDate,
                              String phone, String email) throws SQLException {
        if (email != null) {
            try (PreparedStatement st = con.prepareStatement(
                    "SELECT id FROM patients WHERE email = ? LIMIT 1 FOR UPDATE")) {
                st.setString(1, email);
                try (ResultSet rs = st.executeQuery()) {
                    if (rs.next()) throw new EmailAlreadyInUseException();
                }
            }
        }

        String sql = """
            SELECT id FROM patients
            WHERE LOWER(first_name) = LOWER(?) AND LOWER(last_name) = LOWER(?)
              AND birth_date = ? AND phone <=> ?
            ORDER BY id LIMIT 1 FOR UPDATE
            """;
        try (PreparedStatement st = con.prepareStatement(sql)) {
            st.setString(1, firstName);
            st.setString(2, lastName);
            st.setDate(3, Date.valueOf(birthDate));
            st.setString(4, phone);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    static long insert(Connection con, String firstName, String lastName, LocalDate birthDate,
                       String gender, String phone, String address, String email) throws SQLException {
        try (PreparedStatement st = con.prepareStatement(INSERT, Statement.RETURN_GENERATED_KEYS)) {
            bindPatient(st, firstName, lastName, birthDate, gender, phone, address, email);
            st.executeUpdate();
            try (ResultSet keys = st.getGeneratedKeys()) {
                if (keys.next()) return keys.getLong(1);
            }
        }
        throw new SQLException("Could not read the new patient id");
    }

    static boolean doctorIsActive(Connection con, long doctorId) throws SQLException {
        try (PreparedStatement st = con.prepareStatement(
                "SELECT status FROM doctors WHERE id = ? FOR UPDATE")) {
            st.setLong(1, doctorId);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() && !"inactive".equals(rs.getString(1));
            }
        }
    }

    static boolean isAssigned(Connection con, long doctorId, long patientId) throws SQLException {
        try (PreparedStatement st = con.prepareStatement(
                "SELECT 1 FROM doctor_patients WHERE doctor_id = ? AND patient_id = ?")) {
            st.setLong(1, doctorId);
            st.setLong(2, patientId);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next();
            }
        }
    }

    static int assignedPatientCount(Connection con, long doctorId) throws SQLException {
        try (PreparedStatement st = con.prepareStatement(
                "SELECT COUNT(*) FROM doctor_patients WHERE doctor_id = ?")) {
            st.setLong(1, doctorId);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    static void assign(Connection con, long doctorId, long patientId) throws SQLException {
        try (PreparedStatement st = con.prepareStatement(
                "INSERT INTO doctor_patients (doctor_id, patient_id) VALUES (?, ?)")) {
            st.setLong(1, doctorId);
            st.setLong(2, patientId);
            st.executeUpdate();
        }
    }

    private static void bindPatient(PreparedStatement st, String firstName, String lastName,
                                    LocalDate birthDate, String gender, String phone,
                                    String address, String email) throws SQLException {
        st.setString(1, firstName);
        st.setString(2, lastName);
        st.setDate(3, Date.valueOf(birthDate));
        st.setString(4, email);
        st.setString(5, gender);
        st.setString(6, phone);
        st.setString(7, address);
    }
}
