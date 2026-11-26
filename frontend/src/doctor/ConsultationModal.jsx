'use client'

import { useState } from 'react'
import Modal from '../components/Modal.jsx'
import { Alert, Button, Field } from '../components/ui.jsx'
import { useDoctorData } from './DoctorData.jsx'
import { todayISO } from '../utils/date.js'

const textarea =
  'w-full rounded-[10px] border-[1.5px] border-line bg-field px-3.5 py-2.5 text-ink transition ' +
  'hover:border-line-strong focus:border-primary focus:bg-white focus:ring-4 focus:ring-primary/15 focus:outline-none'

const localTime = () => {
  const now = new Date()
  return `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`
}

export default function ConsultationModal({
  open,
  appointment,
  patient,
  consultation,
  onClose,
  onSaved,
  readOnly = false,
  onEdit,
}) {
  const { addConsultation, updateConsultation, consultationsFor } = useDoctorData()
  const [form, setForm] = useState({
    symptoms: consultation?.symptoms ?? '',
    diagnosis: consultation?.diagnosis ?? '',
    treatment: consultation?.treatment ?? '',
    prescription: consultation?.prescription ?? '',
    notes: consultation?.notes ?? '',
    date: consultation?.date ?? todayISO(),
    time: consultation?.time ?? localTime(),
  })
  const [errors, setErrors] = useState({})
  const [formError, setFormError] = useState('')
  const [saving, setSaving] = useState(false)
  const consultationPatient = appointment?.patient ?? patient
  const patientId = appointment?.patientId ?? patient?.id
  const history = patientId ? consultationsFor(patientId) : []

  const set = (key) => (event) => {
    setForm((current) => ({ ...current, [key]: event.target.value }))
    setErrors((current) => ({ ...current, [key]: undefined }))
    setFormError('')
  }

  const submit = async (event) => {
    event.preventDefault()
    const nextErrors = {}
    if (!form.diagnosis.trim()) nextErrors.diagnosis = 'Enter the diagnosis.'
    if (!form.date) nextErrors.date = 'Choose the consultation date.'
    if (!form.time) nextErrors.time = 'Choose the consultation time.'
    setErrors(nextErrors)
    if (Object.keys(nextErrors).length) return

    setSaving(true)
    setFormError('')
    const data = {
      symptoms: form.symptoms.trim(),
      diagnosis: form.diagnosis.trim(),
      treatment: form.treatment.trim(),
      prescription: form.prescription.trim(),
      notes: form.notes.trim(),
      consultationDate: `${form.date}T${form.time}:00`,
    }
    try {
      if (consultation) await updateConsultation(consultation.id, data)
      else await addConsultation({
        ...(appointment ? { appointmentId: appointment.id } : {}),
        patientId,
        ...data,
      })
      onSaved?.(consultation ? 'Consultation updated' : 'Consultation saved')
      onClose()
    } catch (error) {
      setSaving(false)
      setFormError(error.message)
    }
  }

  const title = readOnly
    ? 'Consultation details'
    : consultation
      ? 'Edit consultation'
      : 'New Consultation'
  const fieldProps = (disabled) => ({ disabled: disabled || readOnly })

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={title}
      footer={(
        <>
          <Button variant="ghost" onClick={onClose}>{readOnly ? 'Close' : 'Cancel'}</Button>
          {readOnly ? (
            <Button onClick={onEdit}>Edit consultation</Button>
          ) : (
            <Button type="submit" form="consultation-form" disabled={saving}>
              {saving ? 'Saving…' : consultation ? 'Save changes' : 'Save consultation'}
            </Button>
          )}
        </>
      )}
    >
      <p className="mb-4 text-[0.92rem] text-ink-soft">
        {consultationPatient && (
          <>
            <span className="font-bold text-ink">Patient: </span>
            <strong className="text-ink">{consultationPatient.name}</strong>
            {appointment && <> · {appointment.date} at {appointment.time}</>}
          </>
        )}
      </p>

      <form id="consultation-form" onSubmit={submit} noValidate className="grid gap-4">
        <div className="grid gap-2">
          <label htmlFor="consult-date" className="text-[0.92rem] font-bold text-ink">Consultation date</label>
          <input id="consult-date" type="date" value={form.date} onChange={set('date')} {...fieldProps(readOnly)} className={textarea} />
          {errors.date && <span className="text-sm text-er">{errors.date}</span>}
        </div>
        <div className="grid gap-2">
          <label htmlFor="consult-time" className="text-[0.92rem] font-bold text-ink">Consultation time</label>
          <input id="consult-time" type="time" value={form.time} onChange={set('time')} {...fieldProps(readOnly)} className={textarea} />
          {errors.time && <span className="text-sm text-er">{errors.time}</span>}
        </div>
        <div className="grid gap-2">
          <label htmlFor="consult-symptoms" className="text-[0.92rem] font-bold text-ink">Symptoms / Description</label>
          <textarea id="consult-symptoms" rows={2} value={form.symptoms} onChange={set('symptoms')} {...fieldProps(readOnly)} className={textarea} />
        </div>
        <Field
          id="consult-diagnosis"
          label="Diagnosis"
          data-autofocus={!readOnly}
          value={form.diagnosis}
          onChange={set('diagnosis')}
          error={errors.diagnosis}
          placeholder="What did you find?"
          {...fieldProps(readOnly)}
        />
        <div className="grid gap-2">
          <label htmlFor="consult-treatment" className="text-[0.92rem] font-bold text-ink">Treatment / recommendations</label>
          <textarea id="consult-treatment" rows={2} value={form.treatment} onChange={set('treatment')} {...fieldProps(readOnly)} className={textarea} />
        </div>
        <div className="grid gap-2">
          <label htmlFor="consult-prescription" className="text-[0.92rem] font-bold text-ink">Prescription</label>
          <textarea id="consult-prescription" rows={2} value={form.prescription} onChange={set('prescription')} {...fieldProps(readOnly)} className={textarea} />
        </div>
        <div className="grid gap-2">
          <label htmlFor="consult-notes" className="text-[0.92rem] font-bold text-ink">Medical notes</label>
          <textarea id="consult-notes" rows={3} value={form.notes} onChange={set('notes')} {...fieldProps(readOnly)} className={textarea} />
        </div>

        {formError && <Alert error>{formError}</Alert>}
      </form>

      {!readOnly && history.length > 0 && (
        <div className="mt-5 border-t border-line pt-4">
          <h3 className="mb-2 text-[0.95rem] font-extrabold">Earlier consultations for this patient</h3>
          <ul className="grid gap-2.5">
            {history.filter((item) => item.id !== consultation?.id).slice(0, 4).map((item) => (
              <li key={item.id} className="rounded-xl bg-field px-3.5 py-2.5 text-[0.9rem]">
                <strong>{item.date || 'Undated'}</strong>
                {item.time ? ` · ${item.time}` : ''} — {item.diagnosis}
                {item.treatment ? <span className="block text-ink-soft">{item.treatment}</span> : null}
              </li>
            ))}
          </ul>
        </div>
      )}
    </Modal>
  )
}
