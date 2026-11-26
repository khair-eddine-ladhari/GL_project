package model;

import java.time.LocalDateTime;

public class Consultation {

    private final int id;
    private final Integer appointmentId;
    private final String symptoms;
    private final String diagnosis;
    private final String treatment;
    private final String prescription;
    private final String notes;
    private final LocalDateTime consultationDate;
    private final Integer patientId;
    private final String patientName;
    private final Integer doctorId;

    public Consultation(int id, Integer appointmentId, String diagnosis, String treatment,
                        String notes, LocalDateTime consultationDate) {
        this(id, appointmentId, null, diagnosis, treatment, null, notes, consultationDate,
            null, null, null);
    }

    public Consultation(int id, Integer appointmentId, String diagnosis, String treatment,
                        String notes, LocalDateTime consultationDate,
                        Integer patientId, String patientName, Integer doctorId) {
        this(id, appointmentId, null, diagnosis, treatment, null, notes, consultationDate,
            patientId, patientName, doctorId);
    }

    public Consultation(int id, Integer appointmentId, String symptoms, String diagnosis,
                        String treatment, String prescription, String notes,
                        LocalDateTime consultationDate, Integer patientId, String patientName,
                        Integer doctorId) {
        this.id = id;
        this.appointmentId = appointmentId;
        this.symptoms = symptoms;
        this.diagnosis = diagnosis;
        this.treatment = treatment;
        this.prescription = prescription;
        this.notes = notes;
        this.consultationDate = consultationDate;
        this.patientId = patientId;
        this.patientName = patientName;
        this.doctorId = doctorId;
    }

    public int getId() {
        return id;
    }

    public Integer getAppointmentId() {
        return appointmentId;
    }

    public String getDiagnosis() {
        return diagnosis;
    }

    public String getSymptoms() {
        return symptoms;
    }

    public String getTreatment() {
        return treatment;
    }

    public String getPrescription() {
        return prescription;
    }

    public String getNotes() {
        return notes;
    }

    public LocalDateTime getConsultationDate() {
        return consultationDate;
    }

    public Integer getPatientId() {
        return patientId;
    }

    public String getPatientName() {
        return patientName;
    }

    public Integer getDoctorId() {
        return doctorId;
    }
}
