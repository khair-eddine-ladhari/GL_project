'use client'

import { useEffect, useMemo, useState } from 'react'
import Link from 'next/link'
import { useParams } from 'next/navigation'
import { api } from '../services/api.js'
import { useDoctorData } from './DoctorData.jsx'
import ConsultationModal from './ConsultationModal.jsx'
import { useToast } from '../components/Toast.jsx'
import {
  Badge, Button, EmptyState, PageHeader, Panel, PillButton, tbl,
} from '../components/ui.jsx'
import { CalendarIcon, SearchIcon } from '../components/Icons.jsx'

const dateTime = (item) => `${item.date || 'Undated'}${item.time ? ` · ${item.time}` : ''}`
const statusLabel = (status) => status.replaceAll('_', ' ').replace(/^\w/, (letter) => letter.toUpperCase())

export default function PatientDetails() {
  const params = useParams()
  const patientId = Number(params.id)
  const { appointments, consultations, loadConsultationHistory } = useDoctorData()
  const toast = useToast()
  const [profileState, setProfileState] = useState({
    patientId: null, patient: null, loading: true, error: '',
  })
  const [consultationOpen, setConsultationOpen] = useState(false)
  const [consultationAppointment, setConsultationAppointment] = useState(null)
  const [consultationRecord, setConsultationRecord] = useState(null)
  const [consultationKey, setConsultationKey] = useState(0)

  useEffect(() => {
    let active = true
    const load = async () => {
      try {
        const [details] = await Promise.all([
          api(`/doctors/me/patients/${patientId}`),
          loadConsultationHistory(patientId),
        ])
        if (active) setProfileState({ patientId, patient: details, loading: false, error: '' })
      } catch (loadError) {
        if (active) setProfileState({ patientId, patient: null, loading: false, error: loadError.message })
      }
    }
    if (Number.isSafeInteger(patientId) && patientId > 0) load()
    return () => { active = false }
  }, [patientId, loadConsultationHistory])

  const validPatientId = Number.isSafeInteger(patientId) && patientId > 0
  const currentProfile = profileState.patientId === patientId
  const loading = validPatientId && (!currentProfile || profileState.loading)
  const error = validPatientId
    ? currentProfile ? profileState.error : ''
    : 'Patient not found.'
  const patient = currentProfile ? profileState.patient : null
  const patientAppointments = useMemo(
    () => appointments.filter((appointment) => appointment.patientId === patientId)
      .sort((a, b) => (b.date + b.time).localeCompare(a.date + a.time)),
    [appointments, patientId],
  )
  const patientConsultations = useMemo(
    () => consultations.filter((consultation) => consultation.patientId === patientId)
      .sort((a, b) => (b.date + b.time).localeCompare(a.date + a.time)),
    [consultations, patientId],
  )

  const recordConsultation = (appointment = null, consultation = null) => {
    setConsultationAppointment(appointment)
    setConsultationRecord(consultation)
    setConsultationKey((key) => key + 1)
    setConsultationOpen(true)
  }

  if (loading) {
    return <p className="py-8 text-sm text-ink-soft" role="status">Loading patient profile…</p>
  }
  if (error || !patient) {
    return (
      <Panel>
        <p className="text-er" role="alert">{error || 'Patient not found.'}</p>
        <Link className="mt-4 inline-block font-bold text-primary hover:underline" href="/doctor/patients">
          Back to patients
        </Link>
      </Panel>
    )
  }

  return (
    <div className="grid max-w-280 gap-6">
      <PageHeader title={patient.name} sub={`${patient.hhId} · Patient profile`}>
        <Button onClick={() => recordConsultation()}>New Consultation</Button>
      </PageHeader>

      <Panel>
        <h2 className="mb-4 text-xl font-extrabold">Patient details</h2>
        <dl className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          <div><dt className="text-sm text-ink-soft">Date of birth</dt><dd className="font-bold">{patient.birthDate || '—'}</dd></div>
          <div><dt className="text-sm text-ink-soft">Gender</dt><dd className="font-bold">{patient.gender || '—'}</dd></div>
          <div><dt className="text-sm text-ink-soft">Phone</dt><dd className="font-bold">{patient.phone || '—'}</dd></div>
          <div><dt className="text-sm text-ink-soft">Email</dt><dd className="font-bold">{patient.email || '—'}</dd></div>
          <div className="sm:col-span-2"><dt className="text-sm text-ink-soft">Address</dt><dd className="font-bold">{patient.address || '—'}</dd></div>
        </dl>
      </Panel>

      <Panel className="overflow-hidden p-0!">
        <div className="p-6 pb-3"><h2 className="text-xl font-extrabold">Appointments</h2></div>
        {patientAppointments.length ? (
          <div className="overflow-x-auto">
            <table className={tbl.table}>
              <thead className={tbl.thead}>
                <tr>
                  <th className={tbl.th}>Date and time</th>
                  <th className={tbl.th}>Reason</th>
                  <th className={tbl.th}>Status</th>
                  <th className={tbl.th}>Action</th>
                </tr>
              </thead>
              <tbody className={tbl.tbody}>
                {patientAppointments.map((appointment) => (
                  <tr key={appointment.id} className={tbl.tr}>
                    <td className={tbl.td}>{appointment.date} · {appointment.time}</td>
                    <td className={tbl.td}>{appointment.reason || '—'}</td>
                    <td className={tbl.td}><Badge tone={appointment.status}>{statusLabel(appointment.status)}</Badge></td>
                    <td className={tbl.actions}>
                      <PillButton
                        onClick={() => recordConsultation(appointment)}
                        disabled={patientConsultations.some((item) => item.appointmentId === appointment.id)}
                      >
                        {patientConsultations.some((item) => item.appointmentId === appointment.id)
                          ? 'Consultation recorded'
                          : 'Record consultation'}
                      </PillButton>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="px-6 pb-6">
            <EmptyState icon={CalendarIcon}><p>No appointments for this patient.</p></EmptyState>
          </div>
        )}
      </Panel>

      <Panel>
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-xl font-extrabold">Patient consultation history</h2>
            <p className="mt-1 text-sm text-ink-soft">Recent records for this assigned patient.</p>
          </div>
        </div>
        {patientConsultations.length ? (
          <ul className="grid gap-3">
            {patientConsultations.map((consultation) => (
              <li key={consultation.id} className="rounded-xl border border-line bg-field px-4 py-3">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div>
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <strong>{dateTime(consultation)}</strong>
                      <span className="text-sm text-ink-soft">
                        {consultation.appointmentId == null ? 'Patient visit' : `Appointment #${consultation.appointmentId}`}
                      </span>
                    </div>
                    <p className="mt-2 font-semibold">{consultation.diagnosis}</p>
                    {consultation.symptoms && <p className="mt-1 text-sm text-ink-soft">{consultation.symptoms}</p>}
                    {consultation.treatment && <p className="mt-1 text-sm text-ink-soft">{consultation.treatment}</p>}
                    {consultation.prescription && <p className="mt-1 text-sm text-ink-soft">Prescription: {consultation.prescription}</p>}
                    {consultation.notes && <p className="mt-1 text-sm text-ink-soft">Notes: {consultation.notes}</p>}
                  </div>
                  <PillButton
                    onClick={() => recordConsultation(
                      patientAppointments.find((appointment) => appointment.id === consultation.appointmentId) ?? null,
                      consultation,
                    )}
                  >
                    View / edit
                  </PillButton>
                </div>
              </li>
            ))}
          </ul>
        ) : (
          <EmptyState icon={SearchIcon}><p>No consultations have been recorded for this patient.</p></EmptyState>
        )}
      </Panel>

      {consultationKey > 0 && (
        <ConsultationModal
          key={consultationKey}
          open={consultationOpen}
          patient={patient}
          appointment={consultationAppointment}
          consultation={consultationRecord}
          onClose={() => {
            setConsultationOpen(false)
            setConsultationAppointment(null)
            setConsultationRecord(null)
          }}
          onSaved={(message) => toast(message)}
        />
      )}
    </div>
  )
}
