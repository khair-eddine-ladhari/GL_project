package dao;

import config.DatabaseConnection;
import model.Consultation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

public class ConsultationDAO {

    private static final String SELECT = """
        SELECT c.id, c.appointment_id, c.patient_id, c.doctor_id, c.symptoms, c.diagnosis,
               c.treatment, c.prescription, c.notes, c.consultation_date,
               CONCAT(p.first_name, ' ', p.last_name) AS patient_name
        FROM consultations c
        JOIN patients p ON p.id = c.patient_id
        """;

    /** Consultation history for one patient, only when that patient is assigned to the doctor. */
    public List<Consultation> getConsultationHistory(long doctorId, long patientId) throws SQLException {
        String sql = SELECT + """
             WHERE c.patient_id = ?
               AND c.doctor_id = ?
               AND EXISTS (SELECT 1 FROM doctor_patients dp
                           WHERE dp.patient_id = c.patient_id AND dp.doctor_id = c.doctor_id)
             ORDER BY c.consultation_date DESC
            """;
        List<Consultation> history = new ArrayList<>();
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(sql)) {
            st.setLong(1, patientId);
            st.setLong(2, doctorId);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) history.add(map(rs));
            }
        }
        return history;
    }

    /** All consultations written by one doctor. */
    public List<Consultation> listByDoctor(long doctorId, int limit) throws SQLException {
        List<Consultation> history = new ArrayList<>();
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(SELECT + " WHERE c.doctor_id = ? ORDER BY c.consultation_date DESC LIMIT ?")) {
            st.setLong(1, doctorId);
            st.setInt(2, limit);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) history.add(map(rs));
            }
        }
        return history;
    }

    /** Administrator activity feed: latest consultations with doctor and patient names. */
    public List<java.util.Map<String, Object>> listRecentWithNames(int limit) throws SQLException {
        String sql = """
            SELECT c.id, c.diagnosis, c.consultation_date,
                   CONCAT(p.first_name, ' ', p.last_name) AS patient_name,
                   CONCAT('Dr. ', d.first_name, ' ', d.last_name) AS doctor_name
            FROM consultations c
            JOIN patients p ON p.id = c.patient_id
            JOIN doctors d ON d.id = c.doctor_id
            ORDER BY c.consultation_date DESC
            LIMIT ?
            """;
        List<java.util.Map<String, Object>> rows = new ArrayList<>();
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(sql)) {
            st.setInt(1, limit);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("diagnosis", rs.getString("diagnosis"));
                    m.put("patientName", rs.getString("patient_name"));
                    m.put("doctorName", rs.getString("doctor_name"));
                    m.put("consultationDate", rs.getTimestamp("consultation_date").toLocalDateTime().toString());
                    rows.add(m);
                }
            }
        }
        return rows;
    }

    public Consultation find(long doctorId, long consultationId) throws SQLException {
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(SELECT + " WHERE c.id = ? AND c.doctor_id = ?")) {
            st.setLong(1, consultationId);
            st.setLong(2, doctorId);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /**
     * Backward-compatible entry point for creating an appointment-linked consultation.
     * It does not impose an appointment status restriction.
     */
    public long create(long doctorId, long appointmentId, String diagnosis, String treatment, String notes)
            throws SQLException {
        return createForAppointment(doctorId, appointmentId, null, null, diagnosis, treatment, null, notes, null);
    }

    public long createForAppointment(long doctorId, long appointmentId, Long patientId,
                                     String symptoms, String diagnosis, String treatment,
                                     String prescription, String notes,
                                     java.time.LocalDateTime consultationDate) throws SQLException {
        String sql = """
            INSERT INTO consultations
                (appointment_id, patient_id, doctor_id, symptoms, diagnosis, treatment,
                 prescription, notes, consultation_date)
            SELECT a.id, a.patient_id, a.doctor_id, ?, ?, ?, ?, ?, COALESCE(?, CURRENT_TIMESTAMP)
            FROM appointments a
            JOIN doctor_patients dp ON dp.doctor_id = a.doctor_id AND dp.patient_id = a.patient_id
            WHERE a.id = ? AND a.doctor_id = ?
              AND (? IS NULL OR a.patient_id = ?)
            """;
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            st.setString(1, symptoms);
            st.setString(2, diagnosis);
            st.setString(3, treatment);
            st.setString(4, prescription);
            st.setString(5, notes);
            st.setTimestamp(6, consultationDate == null ? null : Timestamp.valueOf(consultationDate));
            st.setLong(7, appointmentId);
            st.setLong(8, doctorId);
            if (patientId == null) {
                st.setNull(9, java.sql.Types.INTEGER);
                st.setNull(10, java.sql.Types.INTEGER);
            } else {
                st.setLong(9, patientId);
                st.setLong(10, patientId);
            }
            if (st.executeUpdate() == 0) return -1;
            try (ResultSet keys = st.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1;
            }
        }
    }

    public long createForPatient(long doctorId, long patientId, String symptoms, String diagnosis,
                                 String treatment, String prescription, String notes,
                                 java.time.LocalDateTime consultationDate) throws SQLException {
        String sql = """
            INSERT INTO consultations
                (appointment_id, patient_id, doctor_id, symptoms, diagnosis, treatment,
                 prescription, notes, consultation_date)
            SELECT NULL, dp.patient_id, dp.doctor_id, ?, ?, ?, ?, ?, COALESCE(?, CURRENT_TIMESTAMP)
            FROM doctor_patients dp
            WHERE dp.doctor_id = ? AND dp.patient_id = ?
            """;
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            st.setString(1, symptoms);
            st.setString(2, diagnosis);
            st.setString(3, treatment);
            st.setString(4, prescription);
            st.setString(5, notes);
            st.setTimestamp(6, consultationDate == null ? null : Timestamp.valueOf(consultationDate));
            st.setLong(7, doctorId);
            st.setLong(8, patientId);
            if (st.executeUpdate() == 0) return -1;
            try (ResultSet keys = st.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1;
            }
        }
    }

    public boolean update(long doctorId, long consultationId, String diagnosis, String treatment, String notes)
            throws SQLException {
        return update(doctorId, consultationId, null, diagnosis, treatment, null, notes, null);
    }

    public boolean update(long doctorId, long consultationId, String symptoms, String diagnosis,
                          String treatment, String prescription, String notes,
                          java.time.LocalDateTime consultationDate) throws SQLException {
        String sql = """
            UPDATE consultations c
            SET c.symptoms = ?, c.diagnosis = ?, c.treatment = ?, c.prescription = ?, c.notes = ?,
                c.consultation_date = COALESCE(?, c.consultation_date)
            WHERE c.id = ? AND c.doctor_id = ?
            """;
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement(sql)) {
            st.setString(1, symptoms);
            st.setString(2, diagnosis);
            st.setString(3, treatment);
            st.setString(4, prescription);
            st.setString(5, notes);
            st.setTimestamp(6, consultationDate == null ? null : Timestamp.valueOf(consultationDate));
            st.setLong(7, consultationId);
            st.setLong(8, doctorId);
            return st.executeUpdate() > 0;
        }
    }

    public boolean existsForAppointment(long appointmentId) throws SQLException {
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement("SELECT 1 FROM consultations WHERE appointment_id = ?")) {
            st.setLong(1, appointmentId);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next();
            }
        }
    }

    public long countAll() throws SQLException {
        try (Connection con = DatabaseConnection.getConnection();
             PreparedStatement st = con.prepareStatement("SELECT COUNT(*) FROM consultations");
             ResultSet rs = st.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    private Consultation map(ResultSet rs) throws SQLException {
        int appointmentIdValue = rs.getInt("appointment_id");
        Integer appointmentId = rs.wasNull() ? null : appointmentIdValue;
        Timestamp date = rs.getTimestamp("consultation_date");
        return new Consultation(
            rs.getInt("id"),
            appointmentId,
            rs.getString("symptoms"),
            rs.getString("diagnosis"),
            rs.getString("treatment"),
            rs.getString("prescription"),
            rs.getString("notes"),
            date == null ? null : date.toLocalDateTime(),
            rs.getInt("patient_id"),
            rs.getString("patient_name"),
            rs.getInt("doctor_id")
        );
    }
}
