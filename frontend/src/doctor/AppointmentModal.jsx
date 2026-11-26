'use client'

import { useState } from 'react'
import Modal from '../components/Modal.jsx'
import { Alert, Button, Field, cx } from '../components/ui.jsx'
import { useDoctorData } from './DoctorData.jsx'
import { fromISODate, isPast, todayISO, toMinutes } from '../utils/date.js'

const empty = {
  reason: '',
  date: todayISO(),
  time: '',
  firstName: '',
  lastName: '',
  birthDate: '',
  gender: '',
  phone: '',
  email: '',
  address: '',
}

function toForm(appointment) {
  if (!appointment) return { ...empty }
  return {
    ...empty,
    reason: appointment.reason,
    date: appointment.date,
    time: appointment.time,
  }
}

export default function AppointmentModal({ open, onClose, appointment, onSaved }) {
  const { appointments, patients, profile, addAppointment, updateAppointment } = useDoctorData()
  const [form, setForm] = useState(() => toForm(appointment))
  const [patientMode, setPatientMode] = useState('existing')
  const [patientId, setPatientId] = useState(appointment ? String(appointment.patientId) : '')
  const [errors, setErrors] = useState({})
  const [formError, setFormError] = useState('')
  const [saving, setSaving] = useState(false)
  const isEdit = !!appointment

  const set = (key) => (event) => {
    setForm((current) => ({ ...current, [key]: event.target.value }))
    setErrors((current) => ({ ...current, [key]: undefined, conflict: undefined }))
    setFormError('')
  }

  const warnings = []
  if (form.date) {
    const weekday = fromISODate(form.date).getDay()
    if (!profile.workDays.includes(weekday)) warnings.push('This day is outside your working days.')
  }
  if (form.time) {
    const time = toMinutes(form.time)
    if (time < toMinutes(profile.firstAppointment) || time > toMinutes(profile.lastAppointment)) {
      warnings.push(`This time is outside your hours (${profile.firstAppointment}–${profile.lastAppointment}).`)
    }
  }

  const submit = async (event) => {
    event.preventDefault()
    const nextErrors = {}
    const existing = patientMode === 'existing'
    const selectedPatient = existing ? patients.find((patient) => patient.id === Number(patientId)) : null

    if (existing && !selectedPatient) nextErrors.patientId = 'Select one of your assigned patients.'
    if (!existing && !form.firstName.trim()) nextErrors.firstName = 'Enter the patient’s first name.'
    if (!existing && !form.lastName.trim()) nextErrors.lastName = 'Enter the patient’s last name.'
    if (!existing && !form.birthDate) nextErrors.birthDate = 'Enter the patient’s date of birth.'
    if (!existing && form.birthDate > todayISO()) nextErrors.birthDate = 'Birth date cannot be in the future.'
    if (!existing && form.email && !/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(form.email.trim())) {
      nextErrors.email = 'Enter a valid email address.'
    }
    if (!form.reason.trim()) nextErrors.reason = 'Enter the reason for the visit.'
    if (!form.date) nextErrors.date = 'Pick a date.'
    if (!form.time) nextErrors.time = 'Pick a time.'

    if (!nextErrors.date && !nextErrors.time) {
      const moved = form.date !== appointment?.date || form.time !== appointment?.time
      if (moved && isPast(form.date, form.time)) {
        if (form.date < todayISO()) nextErrors.date = 'This date has passed. Choose today or later.'
        else nextErrors.time = 'This time has passed. Choose a later time.'
      } else if (moved) {
        const start = toMinutes(form.time)
        const clash = appointments.find((item) => {
          if (item.id === appointment?.id || item.date !== form.date) return false
          if (item.status === 'cancelled' || item.status === 'missed') return false
          const other = toMinutes(item.time)
          return start < other + profile.visitLength && other < start + profile.visitLength
        })
        if (clash) {
          nextErrors.conflict = `You already have ${clash.patient.name} at ${clash.time} that day (visits last ${profile.visitLength} minutes).`
        }
      }
    }

    setErrors(nextErrors)
    if (Object.keys(nextErrors).length) return

    setSaving(true)
    setFormError('')
    try {
      if (isEdit) {
        await updateAppointment(appointment.id, {
          patientId: selectedPatient.id,
          reason: form.reason.trim(),
          date: form.date,
          time: form.time,
        })
        onSaved?.(`Updated ${selectedPatient.name}’s appointment`)
      } else {
        const booking = {
          reason: form.reason.trim(),
          date: form.date,
          time: form.time,
          ...(existing
            ? { patientId: selectedPatient.id }
            : {
                patient: {
                  firstName: form.firstName.trim(),
                  lastName: form.lastName.trim(),
                  birthDate: form.birthDate,
                  gender: form.gender || null,
                  phone: form.phone.trim() || null,
                  email: form.email.trim() || null,
                  address: form.address.trim() || null,
                },
              }),
        }
        const saved = await addAppointment(booking)
        onSaved?.(`Booked ${saved.patient.name} for ${form.date} at ${form.time}`)
      }
      onClose()
    } catch (error) {
      setSaving(false)
      setFormError(error.message)
    }
  }

  const field = (key, label, props = {}) => (
    <Field
      id={`appt-${key}`}
      label={label}
      value={form[key]}
      onChange={set(key)}
      error={errors[key]}
      className={cx(props.wide && 'sm:col-span-2')}
      {...props.input}
    />
  )

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={isEdit ? 'Edit appointment' : 'New appointment'}
      footer={(
        <>
          <Button variant="ghost" onClick={onClose}>Cancel</Button>
          <Button type="submit" form="appt-form" disabled={saving}>
            {saving ? 'Saving…' : isEdit ? 'Save changes' : 'Create patient and appointment'}
          </Button>
        </>
      )}
    >
      <form id="appt-form" onSubmit={submit} noValidate className="grid gap-4 sm:grid-cols-2">
        {!isEdit && (
          <div className="grid gap-2 sm:col-span-2">
            <span className="text-[0.92rem] font-bold text-ink">Patient</span>
            <div className="flex flex-wrap gap-2" role="group" aria-label="Patient type">
              <Button
                type="button"
                variant={patientMode === 'existing' ? 'primary' : 'ghost'}
                onClick={() => { setPatientMode('existing'); setErrors({}) }}
              >
                Existing patient
              </Button>
              <Button
                type="button"
                variant={patientMode === 'new' ? 'primary' : 'ghost'}
                onClick={() => { setPatientMode('new'); setErrors({}) }}
              >
                New patient
              </Button>
            </div>
          </div>
        )}

        {(isEdit || patientMode === 'existing') && (
          <div className="grid gap-2 sm:col-span-2">
            <label htmlFor="appt-patientId" className="text-[0.92rem] font-bold text-ink">Assigned patient</label>
            <select
              id="appt-patientId"
              data-autofocus={!isEdit}
              value={patientId}
              onChange={(event) => { setPatientId(event.target.value); setErrors((current) => ({ ...current, patientId: undefined })) }}
              className="w-full rounded-[10px] border-[1.5px] border-line bg-field px-3.5 py-2.5 text-ink focus:border-primary focus:bg-white focus:ring-4 focus:ring-primary/15 focus:outline-none"
            >
              <option value="">Choose an assigned patient…</option>
              {patients.map((patient) => (
                <option key={patient.id} value={patient.id}>
                  {patient.name} · {patient.hhId}
                </option>
              ))}
            </select>
            {errors.patientId && <span className="text-sm text-er">{errors.patientId}</span>}
          </div>
        )}

        {!isEdit && patientMode === 'new' && (
          <>
            {field('firstName', 'First name', { input: { 'data-autofocus': true, autoComplete: 'given-name' } })}
            {field('lastName', 'Last name', { input: { autoComplete: 'family-name' } })}
            {field('birthDate', 'Date of birth', { input: { type: 'date', max: todayISO() } })}
            <div className="grid gap-2">
              <label htmlFor="appt-gender" className="text-[0.92rem] font-bold text-ink">Gender</label>
              <select id="appt-gender" value={form.gender} onChange={set('gender')} className="w-full rounded-[10px] border-[1.5px] border-line bg-field px-3.5 py-2.5 text-ink focus:border-primary focus:bg-white focus:ring-4 focus:ring-primary/15 focus:outline-none">
                <option value="">Select (optional)</option>
                <option value="Female">Female</option>
                <option value="Male">Male</option>
                <option value="Other">Other</option>
                <option value="Prefer not to say">Prefer not to say</option>
              </select>
            </div>
            {field('phone', 'Phone', { input: { type: 'tel', autoComplete: 'tel' } })}
            {field('email', 'Email', { input: { type: 'email', autoComplete: 'email' } })}
            {field('address', 'Address', { wide: true, input: { autoComplete: 'street-address' } })}
          </>
        )}

        {field('reason', 'Reason for visit', { wide: true, input: { placeholder: 'e.g. Follow-up visit' } })}
        {field('date', 'Appointment date', { input: { type: 'date', min: isEdit && appointment.date < todayISO() ? appointment.date : todayISO() } })}
        {field('time', 'Appointment time', { input: { type: 'time', step: 300 } })}

        {errors.conflict && <Alert error className="sm:col-span-2">{errors.conflict}</Alert>}
        {formError && <Alert error className="sm:col-span-2">{formError}</Alert>}
        {warnings.map((warning) => (
          <Alert key={warning} className="sm:col-span-2">{warning}</Alert>
        ))}
      </form>
    </Modal>
  )
}
