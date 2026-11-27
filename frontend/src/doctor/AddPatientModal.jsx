'use client'

import { useState } from 'react'
import Modal from '../components/Modal.jsx'
import { Alert, Button, Field } from '../components/ui.jsx'
import { useDoctorData } from './DoctorData.jsx'
import { todayISO } from '../utils/date.js'

const inputClass =
  'w-full rounded-[10px] border-[1.5px] border-line bg-field px-3.5 py-2.5 text-ink transition ' +
  'hover:border-line-strong focus:border-primary focus:bg-white focus:ring-4 focus:ring-primary/15 focus:outline-none'

const emptyForm = () => ({
  firstName: '',
  lastName: '',
  birthDate: '',
  gender: '',
  phone: '',
  email: '',
  address: '',
})

export default function AddPatientModal({ open, onClose, onSaved }) {
  const { addPatient } = useDoctorData()
  const [form, setForm] = useState(emptyForm)
  const [errors, setErrors] = useState({})
  const [formError, setFormError] = useState('')
  const [saving, setSaving] = useState(false)

  const set = (key) => (event) => {
    setForm((current) => ({ ...current, [key]: event.target.value }))
    setErrors((current) => ({ ...current, [key]: undefined }))
    setFormError('')
  }

  const submit = async (event) => {
    event.preventDefault()
    const nextErrors = {}
    if (!form.firstName.trim()) nextErrors.firstName = 'Enter the patient’s first name.'
    if (!form.lastName.trim()) nextErrors.lastName = 'Enter the patient’s last name.'
    if (!form.birthDate) nextErrors.birthDate = 'Enter the patient’s date of birth.'
    else if (form.birthDate > todayISO()) nextErrors.birthDate = 'Birth date cannot be in the future.'
    if (form.email && !/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(form.email.trim())) {
      nextErrors.email = 'Enter a valid email address.'
    }
    setErrors(nextErrors)
    if (Object.keys(nextErrors).length) return

    setSaving(true)
    setFormError('')
    try {
      const { patient, alreadyAssigned } = await addPatient({
        firstName: form.firstName.trim(),
        lastName: form.lastName.trim(),
        birthDate: form.birthDate,
        gender: form.gender || null,
        phone: form.phone.trim() || null,
        email: form.email.trim() || null,
        address: form.address.trim() || null,
      })
      onSaved?.(alreadyAssigned
        ? `${patient.name} is already in your patient list; no duplicate was created.`
        : `Added ${patient.name} to your patient list.`)
      setForm(emptyForm())
      setErrors({})
      onClose()
    } catch (error) {
      setFormError(error.message)
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Add patient"
      footer={(
        <>
          <Button variant="ghost" onClick={onClose}>Cancel</Button>
          <Button type="submit" form="add-patient-form" disabled={saving}>
            {saving ? 'Saving…' : 'Add patient'}
          </Button>
        </>
      )}
    >
      <form id="add-patient-form" onSubmit={submit} noValidate className="grid gap-4 sm:grid-cols-2">
        <Field
          id="patient-first-name"
          label="First name"
          value={form.firstName}
          onChange={set('firstName')}
          error={errors.firstName}
          data-autofocus
          autoComplete="given-name"
        />
        <Field
          id="patient-last-name"
          label="Last name"
          value={form.lastName}
          onChange={set('lastName')}
          error={errors.lastName}
          autoComplete="family-name"
        />
        <Field
          id="patient-birth-date"
          label="Date of birth"
          type="date"
          max={todayISO()}
          value={form.birthDate}
          onChange={set('birthDate')}
          error={errors.birthDate}
        />
        <div className="grid gap-2">
          <label htmlFor="patient-gender" className="text-[0.92rem] font-bold text-ink">Gender</label>
          <select
            id="patient-gender"
            value={form.gender}
            onChange={set('gender')}
            className={inputClass}
          >
            <option value="">Select (optional)</option>
            <option value="Female">Female</option>
            <option value="Male">Male</option>
            <option value="Other">Other</option>
          </select>
        </div>
        <Field
          id="patient-phone"
          label="Phone"
          value={form.phone}
          onChange={set('phone')}
          inputMode="tel"
          autoComplete="tel"
        />
        <Field
          id="patient-email"
          label="Email"
          type="email"
          value={form.email}
          onChange={set('email')}
          error={errors.email}
          autoComplete="email"
        />
        <div className="grid gap-2 sm:col-span-2">
          <label htmlFor="patient-address" className="text-[0.92rem] font-bold text-ink">Address</label>
          <textarea
            id="patient-address"
            rows={3}
            value={form.address}
            onChange={set('address')}
            className={inputClass}
            autoComplete="street-address"
          />
        </div>
        {formError && (
          <div className="sm:col-span-2">
            <Alert error>{formError}</Alert>
          </div>
        )}
      </form>
    </Modal>
  )
}
