import api.HospitalServer;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import config.DatabaseMigrator;
import dao.AppointmentDAO;
import dao.DoctorDAO;
import dao.PatientDAO;
import dao.UserDAO;
import security.AuthService;
import security.PasswordHasher;

import java.io.ByteArrayOutputStream;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** End-to-end doctor booking and consultation checks on a disposable MySQL database. */
public final class DoctorWorkflowTest {

    private static final String DATABASE_PREFIX = "haven_test_workflow_";
    private static final String HOST_PORT = env("WORKFLOW_TEST_MYSQL_HOST_PORT", "127.0.0.1:3307");
    private static final String USER = env("DB_USER", "root");
    private static final String PASSWORD = env("DB_PASSWORD", "");
    private static final String DATABASE =
        DATABASE_PREFIX + UUID.randomUUID().toString().replace("-", "");
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final String ADMIN_EMAIL = "workflow-admin@haven.test";
    private static final String ADMIN_PASSWORD =
        "WorkflowTest" + UUID.randomUUID().toString().replace("-", "") + "9";
    private static final Map<String, String> ORIGINAL_PROPERTIES = new LinkedHashMap<>();

    private static int failures;
    private static String doctorToken;
    private static String secondDoctorToken;
    private static String adminToken;
    private static long doctorId;
    private static long secondDoctorId;
    private static HttpServer server;

    private DoctorWorkflowTest() {}

    public static void main(String[] args) throws Exception {
        for (String key : new String[] {
                "DB_URL", "ADMIN_EMAIL", "ADMIN_PASSWORD", "PORT", "BIND_ADDRESS" }) {
            String value = System.getenv(key);
            if (value != null && !value.isBlank()) {
                throw new IllegalStateException("Refusing to run with a " + key + " environment override.");
            }
        }
        if (!HOST_PORT.matches("[A-Za-z0-9.-]+:[0-9]{1,5}")) {
            throw new IllegalArgumentException("WORKFLOW_TEST_MYSQL_HOST_PORT must be host:port.");
        }

        boolean databaseCreated = false;
        try {
            createDatabase();
            databaseCreated = true;
            configureDatabase();
            migrate();
            createAccounts();
            server = HospitalServer.start();
            verifyDoctorPatientCreation();
            verifyDoctorPatientDeletion();
            runBookingTests();
            verifyLegacyConsultationMigration();
            runConsultationTests();
            runPatientLimitTest();
            verifyRollback();
            verifyRoleSeparation();
        } catch (Exception error) {
            failures++;
            System.err.println("DoctorWorkflowTest: unexpected failure");
            error.printStackTrace(System.err);
        } finally {
            logout(doctorToken);
            logout(secondDoctorToken);
            logout(adminToken);
            if (server != null) server.stop(0);
            try {
                if (databaseCreated) dropDatabase();
            } catch (Exception error) {
                failures++;
                System.err.println("DoctorWorkflowTest: failed to remove the disposable test database");
                error.printStackTrace(System.err);
            } finally {
                restoreProperties();
            }
        }

        System.out.println(failures == 0
            ? "DoctorWorkflowTest: all checks passed"
            : "DoctorWorkflowTest: " + failures + " check(s) failed");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void createAccounts() throws Exception {
        UserDAO users = new UserDAO();
        DoctorDAO doctors = new DoctorDAO();

        long userId = users.create("workflow-doctor@haven.test",
            PasswordHasher.hash("DoctorWorkflow123"), "DOCTOR", "Workflow Doctor", null);
        doctorId = doctors.create(userId, "Workflow", "Doctor", "General Medicine",
            null, null, "active");

        long secondUserId = users.create("workflow-doctor-two@haven.test",
            PasswordHasher.hash("SecondWorkflow123"), "DOCTOR", "Second Workflow Doctor", null);
        secondDoctorId = doctors.create(secondUserId, "Second", "Doctor", "Pediatrics",
            null, null, "active");

        doctorToken = AuthService.login("workflow-doctor@haven.test",
            "DoctorWorkflow123", "DOCTOR", "workflow-test-doctor").token();
        secondDoctorToken = AuthService.login("workflow-doctor-two@haven.test",
            "SecondWorkflow123", "DOCTOR", "workflow-test-second-doctor").token();
        adminToken = AuthService.login(ADMIN_EMAIL, ADMIN_PASSWORD, "ADMIN",
            "workflow-test-admin").token();
    }

    private static void verifyDoctorPatientCreation() throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("firstName", "Direct");
        body.addProperty("lastName", "Patient");
        body.addProperty("birthDate", "1992-05-10");
        body.addProperty("gender", "Female");
        body.addProperty("phone", "55123456");
        body.addProperty("email", "direct-patient@haven.test");
        body.addProperty("address", "Test address");

        Response created = request("POST", "/api/doctors/me/patients", doctorToken, body);
        JsonObject createdJson = JsonParser.parseString(created.body).getAsJsonObject();
        check(created.status == 201
                && createdJson.get("name").getAsString().equals("Direct Patient")
                && createdJson.has("hhId"),
            "doctor can create an assigned patient");

        long patientId = createdJson.get("id").getAsLong();
        check(new PatientDAO().getPatientById(doctorId, patientId) != null,
            "created patient is assigned to the authenticated doctor");
        Response assignedPatients = request("GET", "/api/doctors/me/patients", doctorToken, null);
        check(assignedPatients.status == 200
                && includesPatient(assignedPatients, patientId),
            "new patient appears in the doctor's patient list");

        long patientsBeforeDuplicateEmail = count("patients");
        Response duplicate = request("POST", "/api/doctors/me/patients", doctorToken, body);
        JsonObject duplicateJson = JsonParser.parseString(duplicate.body).getAsJsonObject();
        check(duplicate.status == 409
                && duplicateJson.get("error").getAsString().contains("email is already used")
                && count("patients") == patientsBeforeDuplicateEmail,
            "doctor patient creation clearly rejects an email already used by another patient");

        JsonObject sameEmailDifferentPatient = body.deepCopy();
        sameEmailDifferentPatient.addProperty("firstName", "Baha");
        sameEmailDifferentPatient.addProperty("lastName", "Ladhari");
        sameEmailDifferentPatient.addProperty("birthDate", "2000-12-12");
        sameEmailDifferentPatient.addProperty("phone", "xxxx");
        long patientsBeforeDifferentDetails = count("patients");
        Response emailConflict = request("POST", "/api/doctors/me/patients",
            doctorToken, sameEmailDifferentPatient);
        check(emailConflict.status == 409
                && JsonParser.parseString(emailConflict.body).getAsJsonObject()
                    .get("error").getAsString().contains("email is already used")
                && count("patients") == patientsBeforeDifferentDetails,
            "same email with different patient details does not return the existing patient");

        JsonObject demographicDuplicate = body.deepCopy();
        demographicDuplicate.remove("email");
        Response reusedByDemographics = request("POST", "/api/doctors/me/patients",
            doctorToken, demographicDuplicate);
        check(reusedByDemographics.status == 201
                && JsonParser.parseString(reusedByDemographics.body).getAsJsonObject()
                    .get("id").getAsLong() == patientId,
            "duplicate patients without email are reused by matching demographics");

        body.addProperty("email", "future-patient@haven.test");
        body.addProperty("birthDate", "2030-01-01");
        check(request("POST", "/api/doctors/me/patients", doctorToken, body).status == 400,
            "doctor patient creation rejects future birth dates");
    }

    private static void verifyDoctorPatientDeletion() throws Exception {
        PatientDAO patients = new PatientDAO();
        long patientId = patients.createWithDoctor(
            "Delete", "Target", LocalDate.of(1988, 3, 14), "Other", "55123457",
            "Deletion test address", "delete-target@haven.test", doctorId);
        check(patientId > 0 && patients.assignDoctor(patientId, secondDoctorId),
            "deletion test patient is assigned to two doctors");

        JsonObject firstBooking = new JsonObject();
        firstBooking.addProperty("patientId", patientId);
        firstBooking.addProperty("appointmentDate", "2027-01-13T10:00:00");
        Response firstAppointment = request("POST", "/api/doctors/me/appointments", doctorToken, firstBooking);
        JsonObject secondBooking = new JsonObject();
        secondBooking.addProperty("patientId", patientId);
        secondBooking.addProperty("appointmentDate", "2027-01-14T10:00:00");
        Response secondAppointment = request("POST", "/api/doctors/me/appointments",
            secondDoctorToken, secondBooking);
        check(firstAppointment.status == 201 && secondAppointment.status == 201,
            "deletion test patient has appointments for both assigned doctors");

        long firstAppointmentId = JsonParser.parseString(firstAppointment.body)
            .getAsJsonObject().get("id").getAsLong();
        long secondAppointmentId = JsonParser.parseString(secondAppointment.body)
            .getAsJsonObject().get("id").getAsLong();
        Response firstConsultation = request("POST", "/api/doctors/me/consultations",
            doctorToken, consultationBody(firstAppointmentId, "First symptoms", "First diagnosis"));
        Response secondConsultation = request("POST", "/api/doctors/me/consultations",
            secondDoctorToken, consultationBody(secondAppointmentId, "Second symptoms", "Second diagnosis"));
        check(firstConsultation.status == 201 && secondConsultation.status == 201,
            "deletion test patient has consultations for both assigned doctors");

        long foreignPatientId = patients.createWithDoctor(
            "Foreign", "Patient", LocalDate.of(1989, 6, 20), "Other", null,
            null, "foreign-delete@haven.test", doctorId);
        Response denied = request("DELETE", "/api/doctors/me/patients/" + foreignPatientId,
            secondDoctorToken, null);
        check(denied.status == 404 && patients.findById(foreignPatientId) != null,
            "doctor cannot delete a patient who is not assigned to them");
        check(request("DELETE", "/api/doctors/me/patients/" + patientId,
                "invalid-workflow-token", null).status == 401,
            "patient deletion requires authentication");

        Response deleted = request("DELETE", "/api/doctors/me/patients/" + patientId, doctorToken, null);
        check(deleted.status == 204, "assigned patient can be permanently deleted");
        check(patients.findById(patientId) == null,
            "permanent deletion removes the patient record");
        check(!patientAssigned(doctorId, patientId) && !patientAssigned(secondDoctorId, patientId),
            "permanent deletion removes all doctor assignments");
        check(countForPatient("appointments", patientId) == 0
                && countForPatient("consultations", patientId) == 0,
            "permanent deletion removes all associated appointments and consultations");
        check(patients.findById(foreignPatientId) != null,
            "deleting another patient does not affect unrelated patient records");
        check(request("DELETE", "/api/doctors/me/patients/" + patientId, doctorToken, null).status == 404,
            "deleted patients are no longer available for deletion");
    }

    private static void runBookingTests() throws Exception {
        long before = count("patients");
        JsonObject missing = new JsonObject();
        missing.add("patient", new JsonObject());
        missing.addProperty("appointmentDate", "2027-01-15T10:00:00");
        Response invalid = request("POST", "/api/doctors/me/appointments", doctorToken, missing);
        check(invalid.status == 400, "new patient required fields are validated");
        check(count("patients") == before, "invalid new-patient request creates no patient");

        JsonObject invalidDate = bookingBody("Future", "Birthdate", "future-birth@haven.test",
            "2027-01-15T10:00:00", "Invalid birth date");
        invalidDate.getAsJsonObject("patient").addProperty("birthDate", "2030-01-01");
        check(request("POST", "/api/doctors/me/appointments", doctorToken, invalidDate).status == 400,
            "future patient birth dates are rejected");
        invalidDate.getAsJsonObject("patient").addProperty("birthDate", "1990-04-12");
        invalidDate.addProperty("appointmentDate", "not-a-date");
        check(request("POST", "/api/doctors/me/appointments", doctorToken, invalidDate).status == 400,
            "invalid appointment date-times are rejected");
        check(count("patients") == before, "invalid dates create no patient or appointment");

        JsonObject body = bookingBody("New", "Patient", "new-patient@haven.test",
            "2027-01-15T10:00:00", "Initial consultation");
        body.addProperty("doctorId", secondDoctorId);
        Response created = request("POST", "/api/doctors/me/appointments", doctorToken, body);
        check(created.status == 201, "doctor creates patient and appointment in one request");
        JsonObject result = JsonParser.parseString(created.body).getAsJsonObject();
        JsonObject patient = result.getAsJsonObject("patient");
        long patientId = patient.get("id").getAsLong();
        long appointmentId = result.get("id").getAsLong();
        check(result.get("patientCreated").getAsBoolean(), "new patient creation is reported");
        check(patient.get("email").getAsString().equals("new-patient@haven.test"),
            "new patient contact details are returned");
        check(result.get("doctorId").getAsLong() == doctorId,
            "doctor identity is derived from the session, not request doctorId");
        check(patientAssigned(doctorId, patientId), "new patient is assigned to the authenticated doctor");

        JsonObject duplicate = bookingBody("Different", "Name", "new-patient@haven.test",
            "2027-01-16T10:00:00", "Follow-up");
        long patientsBeforeEmailConflict = count("patients");
        long appointmentsBeforeEmailConflict = count("appointments");
        Response emailConflict = request("POST", "/api/doctors/me/appointments", doctorToken, duplicate);
        check(emailConflict.status == 409
                && JsonParser.parseString(emailConflict.body).getAsJsonObject()
                    .get("error").getAsString().contains("email is already used"),
            "booking rejects an email already associated with a different patient");
        check(count("patients") == patientsBeforeEmailConflict
                && count("appointments") == appointmentsBeforeEmailConflict,
            "email conflict creates neither a patient nor an appointment");

        JsonObject existing = new JsonObject();
        existing.addProperty("patientId", patientId);
        existing.addProperty("appointmentDate", "2027-01-17T10:00:00");
        existing.addProperty("reason", "Existing patient follow-up");
        Response existingBooking = request("POST", "/api/doctors/me/appointments", doctorToken, existing);
        check(existingBooking.status == 201, "existing assigned patient appointment still works");

        JsonObject otherPatient = new JsonObject();
        otherPatient.addProperty("patientId", 2147483000);
        otherPatient.addProperty("appointmentDate", "2027-01-17T11:00:00");
        Response unassigned = request("POST", "/api/doctors/me/appointments", doctorToken, otherPatient);
        check(unassigned.status == 404, "existing patient IDs cannot assign another doctor's patient");

        scheduledAppointmentId = appointmentId;
        scheduledPatientId = patientId;
    }

    private static long scheduledAppointmentId;
    private static long scheduledPatientId;
    private static long secondDoctorConsultationId;
    private static long consultationId;

    private static void runConsultationTests() throws Exception {
        JsonObject consultation = consultationBody(scheduledAppointmentId, "Symptoms", "Diagnosis A");
        Response eligible = request("GET", "/api/doctors/me/consultations/eligible", doctorToken, null);
        check(eligible.status == 200 && includesAppointment(eligible, scheduledAppointmentId),
            "appointments of any status without consultations are eligible");
        JsonObject inProgress = new JsonObject();
        inProgress.addProperty("status", "in_progress");
        Response started = request("PATCH",
            "/api/doctors/me/appointments/" + scheduledAppointmentId + "/status", doctorToken, inProgress);
        check(started.status == 200, "scheduled appointment can enter the in-progress status");

        consultation.addProperty("consultationDate", "2027-01-15T11:30:00");
        consultation.addProperty("symptoms", "Headache and fatigue");
        consultation.addProperty("prescription", "Prescription details");
        Response created = request("POST", "/api/doctors/me/consultations", doctorToken, consultation);
        check(created.status == 201
                && new AppointmentDAO().find(doctorId, scheduledAppointmentId).getStatus().equals("in_progress"),
            "in-progress appointment accepts a consultation without changing its status");
        JsonObject createdJson = JsonParser.parseString(created.body).getAsJsonObject();
        consultationId = createdJson.get("id").getAsLong();
        check(createdJson.get("symptoms").getAsString().equals("Headache and fatigue")
                && createdJson.get("prescription").getAsString().equals("Prescription details")
                && createdJson.get("appointmentId").getAsLong() == scheduledAppointmentId,
            "appointment consultation preserves its association and clinical fields");

        Response duplicate = request("POST", "/api/doctors/me/consultations", doctorToken, consultation);
        check(duplicate.status == 409, "duplicate consultation for an appointment is rejected");

        JsonObject complete = new JsonObject();
        complete.addProperty("status", "completed");
        Response completed = request("PATCH",
            "/api/doctors/me/appointments/" + scheduledAppointmentId + "/status", doctorToken, complete);
        check(completed.status == 200, "appointment status can be completed independently of its consultation");

        Response detail = request("GET", "/api/doctors/me/consultations/" + consultationId, doctorToken, null);
        check(detail.status == 200
                && JsonParser.parseString(detail.body).getAsJsonObject().get("appointmentId").getAsLong()
                    == scheduledAppointmentId,
            "doctor can retrieve consultation details");

        JsonObject update = consultationBody(scheduledAppointmentId, "Updated symptoms", "Updated diagnosis");
        update.remove("appointmentId");
        update.addProperty("consultationDate", "2027-01-15T12:15:00");
        update.addProperty("prescription", "Updated prescription");
        Response updated = request("PUT", "/api/doctors/me/consultations/" + consultationId, doctorToken, update);
        JsonObject updatedJson = JsonParser.parseString(updated.body).getAsJsonObject();
        check(updated.status == 200
                && updatedJson.get("diagnosis").getAsString().equals("Updated diagnosis")
                && updatedJson.get("prescription").getAsString().equals("Updated prescription"),
            "doctor can update an existing consultation");

        JsonObject partialUpdate = new JsonObject();
        partialUpdate.addProperty("diagnosis", "Partial update");
        Response preserved = request("PUT",
            "/api/doctors/me/consultations/" + consultationId, doctorToken, partialUpdate);
        JsonObject preservedJson = JsonParser.parseString(preserved.body).getAsJsonObject();
        check(preserved.status == 200
                && preservedJson.get("symptoms").getAsString().equals("Updated symptoms")
                && preservedJson.get("prescription").getAsString().equals("Updated prescription"),
            "legacy partial updates preserve newly added consultation fields");

        JsonObject directConsultation = consultationBody(scheduledAppointmentId, "Follow-up symptoms", "Follow-up diagnosis");
        directConsultation.remove("appointmentId");
        directConsultation.addProperty("patientId", scheduledPatientId);
        Response direct = request("POST", "/api/doctors/me/consultations", doctorToken, directConsultation);
        JsonObject directJson = JsonParser.parseString(direct.body).getAsJsonObject();
        check(direct.status == 201
                && directJson.get("appointmentId").isJsonNull()
                && directJson.get("patientId").getAsLong() == scheduledPatientId,
            "patient-profile consultation is saved without an appointment");
        long directConsultationId = directJson.get("id").getAsLong();
        Response directDetails = request("GET",
            "/api/doctors/me/consultations/" + directConsultationId, doctorToken, null);
        check(directDetails.status == 200
                && JsonParser.parseString(directDetails.body).getAsJsonObject()
                    .get("appointmentId").isJsonNull(),
            "patient-profile consultations can be retrieved without an appointment");
        check(request("POST", "/api/doctors/me/consultations",
                "invalid-workflow-token", directConsultation).status == 401,
            "unauthenticated requests cannot record consultations");

        Response secondDirect = request("POST", "/api/doctors/me/consultations",
            doctorToken, directConsultation);
        check(secondDirect.status == 201
                && JsonParser.parseString(secondDirect.body).getAsJsonObject()
                    .get("appointmentId").isJsonNull(),
            "multiple unlinked patient consultations are allowed");
        long secondDirectId = JsonParser.parseString(secondDirect.body)
            .getAsJsonObject().get("id").getAsLong();
        JsonObject directUpdate = new JsonObject();
        directUpdate.addProperty("diagnosis", "Updated direct diagnosis");
        directUpdate.addProperty("symptoms", "Updated direct description");
        directUpdate.addProperty("treatment", "Updated direct treatment");
        directUpdate.addProperty("consultationDate", "2027-01-16T14:30:00");
        Response directUpdated = request("PUT",
            "/api/doctors/me/consultations/" + secondDirectId, doctorToken, directUpdate);
        JsonObject directUpdatedJson = JsonParser.parseString(directUpdated.body).getAsJsonObject();
        check(directUpdated.status == 200
                && directUpdatedJson.get("appointmentId").isJsonNull()
                && directUpdatedJson.get("diagnosis").getAsString().equals("Updated direct diagnosis"),
            "unlinked patient consultation can be updated");

        Response history = request("GET",
            "/api/doctors/me/patients/" + scheduledPatientId + "/consultations", doctorToken, null);
        check(history.status == 200
                && JsonParser.parseString(history.body).getAsJsonArray().size() == 3,
            "appointment and direct consultations appear in assigned patient history");
        Response patientDetails = request("GET",
            "/api/doctors/me/patients/" + scheduledPatientId, doctorToken, null);
        check(patientDetails.status == 200
                && JsonParser.parseString(patientDetails.body).getAsJsonObject()
                    .get("consultations").getAsInt() == 3,
            "patient profile consultation count includes unlinked consultations");
        Response eligibleAfter = request("GET", "/api/doctors/me/consultations/eligible", doctorToken, null);
        check(eligibleAfter.status == 200
                && !includesAppointment(eligibleAfter, scheduledAppointmentId),
            "consulted appointment is no longer available for a duplicate consultation");

        long otherPatientId = new PatientDAO().createWithDoctor(
            "Other", "DoctorPatient", LocalDate.of(1990, 1, 1), "Other", null,
            null, "other-doctor-patient@haven.test", secondDoctorId);
        check(otherPatientId > 0, "second doctor test patient is assigned");
        JsonObject otherAppointment = new JsonObject();
        otherAppointment.addProperty("patientId", otherPatientId);
        otherAppointment.addProperty("appointmentDate", "2027-01-18T10:00:00");
        Response otherBooking = request("POST", "/api/doctors/me/appointments",
            secondDoctorToken, otherAppointment);
        long otherAppointmentId = JsonParser.parseString(otherBooking.body)
            .getAsJsonObject().get("id").getAsLong();
        request("PATCH", "/api/doctors/me/appointments/" + otherAppointmentId + "/status",
            secondDoctorToken, complete);
        JsonObject otherConsultation = consultationBody(otherAppointmentId, "Private symptoms", "Private diagnosis");
        Response otherCreated = request("POST", "/api/doctors/me/consultations",
            secondDoctorToken, otherConsultation);
        secondDoctorConsultationId = JsonParser.parseString(otherCreated.body)
            .getAsJsonObject().get("id").getAsLong();

        check(request("GET", "/api/doctors/me/consultations/" + secondDoctorConsultationId,
                doctorToken, null).status == 404,
            "a doctor cannot read another doctor's consultation");
        check(request("GET", "/api/doctors/me/patients/" + otherPatientId + "/consultations",
                doctorToken, null).status == 404,
            "a doctor cannot read another doctor's patient history");
        JsonObject foreignConsultation = consultationBody(otherAppointmentId, "Cross-scope", "Denied");
        check(request("POST", "/api/doctors/me/consultations", doctorToken, foreignConsultation).status == 404,
            "a doctor cannot create consultation for another doctor's appointment");
        JsonObject foreignPatientConsultation = consultationBody(otherAppointmentId, "Cross-scope", "Denied");
        foreignPatientConsultation.remove("appointmentId");
        foreignPatientConsultation.addProperty("patientId", otherPatientId);
        check(request("POST", "/api/doctors/me/consultations",
                doctorToken, foreignPatientConsultation).status == 404,
            "a doctor cannot create an unlinked consultation for another doctor's patient");
    }

    private static void verifyLegacyConsultationMigration() throws Exception {
        try (Connection con = openDatabase(); Statement st = con.createStatement()) {
            st.executeUpdate("ALTER TABLE appointments MODIFY COLUMN status "
                + "enum('scheduled','completed','cancelled','missed') NOT NULL DEFAULT 'scheduled'");
            st.executeUpdate("ALTER TABLE consultations DROP FOREIGN KEY fk_consultations_assignment");
            st.executeUpdate("ALTER TABLE consultations DROP INDEX idx_consultations_patient_date");
            st.executeUpdate("ALTER TABLE consultations DROP INDEX idx_consultations_doctor_date");
            st.executeUpdate("ALTER TABLE consultations DROP COLUMN patient_id, DROP COLUMN doctor_id");
            st.executeUpdate("ALTER TABLE consultations MODIFY COLUMN appointment_id int NOT NULL");
            try (PreparedStatement insert = con.prepareStatement("""
                    INSERT INTO consultations
                        (appointment_id, symptoms, diagnosis, treatment, prescription, notes, consultation_date)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """)) {
                insert.setLong(1, scheduledAppointmentId);
                insert.setString(2, "Legacy symptoms");
                insert.setString(3, "Legacy diagnosis");
                insert.setString(4, "Legacy treatment");
                insert.setString(5, "Legacy prescription");
                insert.setString(6, "Legacy notes");
                insert.setTimestamp(7, Timestamp.valueOf("2027-01-15 09:00:00"));
                insert.executeUpdate();
            }
        }

        migrate();
        try (Connection con = openDatabase();
             PreparedStatement query = con.prepareStatement("""
                 SELECT c.patient_id, c.doctor_id, c.symptoms, c.diagnosis, c.prescription
                 FROM consultations c WHERE c.appointment_id = ?
                 """)) {
            query.setLong(1, scheduledAppointmentId);
            try (ResultSet rs = query.executeQuery()) {
                check(rs.next()
                        && rs.getLong("patient_id") == scheduledPatientId
                        && rs.getLong("doctor_id") == doctorId
                        && rs.getString("symptoms").equals("Legacy symptoms")
                        && rs.getString("diagnosis").equals("Legacy diagnosis")
                        && rs.getString("prescription").equals("Legacy prescription"),
                    "migration backfills consultation ownership without changing clinical data");
            }
        }
        try (Connection con = openDatabase();
             ResultSet column = con.getMetaData().getColumns(
                 con.getCatalog(), null, "consultations", "appointment_id")) {
            check(column.next()
                    && column.getInt("NULLABLE") == java.sql.DatabaseMetaData.columnNullable,
                "migration makes the appointment link nullable");
        }
        try (Connection con = openDatabase();
             PreparedStatement query = con.prepareStatement("""
                 SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'appointments' AND COLUMN_NAME = 'status'
                 """);
             ResultSet rs = query.executeQuery()) {
            check(rs.next() && rs.getString(1).contains("in_progress"),
                "migration adds the in-progress appointment status");
        }
        try (Connection con = openDatabase();
             PreparedStatement delete = con.prepareStatement(
                 "DELETE FROM consultations WHERE appointment_id = ?")) {
            delete.setLong(1, scheduledAppointmentId);
            delete.executeUpdate();
        }
    }

    private static void runPatientLimitTest() throws Exception {
        PatientDAO patients = new PatientDAO();
        long capacity = new DoctorDAO().countPatients(doctorId);
        int i = 0;
        while (capacity < 30) {
            long id = patients.create("Limit" + i, "Patient", LocalDate.of(1980, 1, 1),
                null, null, null);
            check(patients.assignDoctor(id, doctorId), "test setup assigns patient within capacity");
            capacity++;
            i++;
        }
        check(new DoctorDAO().countPatients(doctorId) == 30, "doctor assignment count reaches 30");
        long before = count("patients");
        JsonObject overLimit = bookingBody("Over", "Limit", "over-limit@haven.test",
            "2027-01-20T10:00:00", "Capacity test");
        Response rejected = request("POST", "/api/doctors/me/appointments", doctorToken, overLimit);
        check(rejected.status == 409, "31st active patient assignment is rejected");
        check(count("patients") == before, "capacity rejection creates no orphan patient");
    }

    private static void verifyRollback() throws Exception {
        PatientDAO patients = new PatientDAO();
        long beforePatients = count("patients");
        long beforeAppointments = count("appointments");
        long beforeAssignments = new DoctorDAO().countPatients(secondDoctorId);
        try {
            new AppointmentDAO().createForDoctor(secondDoctorId, null, "Rollback", "Patient",
                LocalDate.of(1991, 1, 1), "rollback@haven.test", null, null, null,
                LocalDateTime.of(2027, 1, 22, 10, 0), "x".repeat(256));
            check(false, "overlong appointment reason triggers a database failure");
        } catch (SQLException expected) {
            check(true, "overlong appointment reason triggers a database failure");
        }
        check(count("patients") == beforePatients, "failed appointment rolls back patient insertion");
        check(count("appointments") == beforeAppointments, "failed appointment leaves no appointment");
        check(new DoctorDAO().countPatients(secondDoctorId) == beforeAssignments,
            "failed appointment rolls back doctor assignment");
    }

    private static void verifyRoleSeparation() throws Exception {
        check(request("GET", "/api/doctors/me/appointments", adminToken, null).status == 403,
            "administrator session cannot access doctor-only endpoints");
        check(request("DELETE", "/api/doctors/me/patients/" + scheduledPatientId,
                adminToken, null).status == 403,
            "administrator session cannot use the doctor patient deletion endpoint");
    }

    private static JsonObject bookingBody(String firstName, String lastName, String email,
                                          String date, String reason) {
        JsonObject patient = new JsonObject();
        patient.addProperty("firstName", firstName);
        patient.addProperty("lastName", lastName);
        patient.addProperty("birthDate", "1990-04-12");
        patient.addProperty("email", email);
        patient.addProperty("phone", "555-0100");
        patient.addProperty("address", "Test address");
        JsonObject body = new JsonObject();
        body.add("patient", patient);
        body.addProperty("appointmentDate", date);
        body.addProperty("reason", reason);
        return body;
    }

    private static JsonObject consultationBody(long appointmentId, String symptoms, String diagnosis) {
        JsonObject body = new JsonObject();
        body.addProperty("appointmentId", appointmentId);
        body.addProperty("symptoms", symptoms);
        body.addProperty("diagnosis", diagnosis);
        body.addProperty("treatment", "Treatment");
        body.addProperty("prescription", "Prescription");
        body.addProperty("notes", "Notes");
        return body;
    }

    private static Response request(String method, String path, String token, JsonObject body)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder()
            .uri(URI.create("http://127.0.0.1:" + appConfigPort() + path))
            .timeout(Duration.ofSeconds(10))
            .header("Authorization", "Bearer " + token);
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(
                    body.toString(), StandardCharsets.UTF_8));
        }
        HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(), response.body());
    }

    private static boolean includesAppointment(Response response, long appointmentId) {
        JsonArray appointments = JsonParser.parseString(response.body).getAsJsonArray();
        for (JsonElement item : appointments) {
            if (item.getAsJsonObject().get("id").getAsLong() == appointmentId) return true;
        }
        return false;
    }

    private static boolean includesPatient(Response response, long patientId) {
        JsonArray patients = JsonParser.parseString(response.body).getAsJsonArray();
        for (JsonElement item : patients) {
            if (item.getAsJsonObject().get("id").getAsLong() == patientId) return true;
        }
        return false;
    }

    private static int appConfigPort() {
        return Integer.parseInt(System.getProperty("PORT"));
    }

    private record Response(int status, String body) {}

    private static boolean patientAssigned(long doctorId, long patientId) throws SQLException {
        try (Connection con = openDatabase();
             PreparedStatement st = con.prepareStatement(
                 "SELECT 1 FROM doctor_patients WHERE doctor_id = ? AND patient_id = ?")) {
            st.setLong(1, doctorId);
            st.setLong(2, patientId);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static long count(String table) throws SQLException {
        if (!table.matches("[a-z_]+")) throw new IllegalArgumentException("Unexpected test table.");
        try (Connection con = openDatabase();
             Statement st = con.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    private static long countForPatient(String table, long patientId) throws SQLException {
        if (!table.matches("[a-z_]+")) throw new IllegalArgumentException("Unexpected test table.");
        try (Connection con = openDatabase();
             PreparedStatement st = con.prepareStatement(
                 "SELECT COUNT(*) FROM " + table + " WHERE patient_id = ?")) {
            st.setLong(1, patientId);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    private static void createDatabase() throws SQLException {
        try (Connection con = DriverManager.getConnection(serverUrl(), USER, PASSWORD);
             Statement st = con.createStatement()) {
            st.executeUpdate("CREATE DATABASE `" + DATABASE
                + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
    }

    private static void dropDatabase() throws SQLException {
        if (!DATABASE.startsWith(DATABASE_PREFIX)
            || !DATABASE.substring(DATABASE_PREFIX.length()).matches("[a-f0-9]{32}")) {
            throw new IllegalStateException("Refusing to drop an unexpected test database.");
        }
        try (Connection con = DriverManager.getConnection(serverUrl(), USER, PASSWORD);
             Statement st = con.createStatement()) {
            st.executeUpdate("DROP DATABASE `" + DATABASE + "`");
        }
    }

    private static void configureDatabase() throws Exception {
        String port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = String.valueOf(socket.getLocalPort());
        }
        setProperty("PORT", port);
        setProperty("BIND_ADDRESS", "127.0.0.1");
        setProperty("DB_URL", "jdbc:mysql://" + HOST_PORT + "/" + DATABASE
            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        setProperty("DB_USER", USER);
        setProperty("DB_PASSWORD", PASSWORD);
        setProperty("ADMIN_EMAIL", ADMIN_EMAIL);
        setProperty("ADMIN_PASSWORD", ADMIN_PASSWORD);
    }

    private static void migrate() throws SQLException {
        DatabaseMigrator.migrate(new java.io.PrintStream(new ByteArrayOutputStream()));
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

    private static void logout(String token) {
        if (token == null) return;
        try {
            AuthService.logout(token);
        } catch (SQLException ignored) {
            check(false, "test session is revoked");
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
