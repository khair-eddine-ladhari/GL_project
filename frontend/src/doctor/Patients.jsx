'use client'

import { useMemo, useState } from 'react'
import Link from 'next/link'
import { useDoctorData } from './DoctorData.jsx'
import ConsultationModal from './ConsultationModal.jsx'
import { useToast } from '../components/Toast.jsx'
import { Avatar, Button, EmptyState, PageHeader, Panel, SearchBox, buttonClass, cx, tbl } from '../components/ui.jsx'
import { initials } from '../utils/date.js'
import { EyeIcon, PlusIcon, SearchIcon } from '../components/Icons.jsx'

export default function Patients() {
  const { patients } = useDoctorData()
  const toast = useToast()
  const [query, setQuery] = useState('')
  const [consultation, setConsultation] = useState({ open: false, patient: null, key: 0 })
  const rows = useMemo(() => {
    const needle = query.trim().toLowerCase()
    return patients
      .filter((patient) => !needle || [
        patient.name, patient.hhId, patient.phone, patient.email,
      ].join(' ').toLowerCase().includes(needle))
      .sort((a, b) => a.name.localeCompare(b.name))
  }, [patients, query])

  const openConsultation = (patient) => {
    setConsultation((current) => ({ open: true, patient, key: current.key + 1 }))
  }

  return (
    <div className="grid max-w-280 gap-6">
      <PageHeader
        title="My patients"
        sub={`${rows.length}${query.trim() ? ` of ${patients.length}` : ''} assigned patients`}
      >
        <SearchBox value={query} onChange={setQuery} placeholder="Search patients" label="Search patients" />
      </PageHeader>

      <Panel className="overflow-hidden p-0!">
        {rows.length ? (
          <div className="overflow-x-auto">
            <table className={tbl.table}>
              <thead className={tbl.thead}>
                <tr>
                  <th className={tbl.th}>Patient</th>
                  <th className={tbl.th}>Phone</th>
                  <th className={tbl.th}>Email</th>
                  <th className={cx(tbl.th, 'pr-6 text-right max-md:text-left')}>Actions</th>
                </tr>
              </thead>
              <tbody className={tbl.tbody}>
                {rows.map((patient) => (
                  <tr key={patient.id} className={tbl.tr}>
                    <td className={tbl.td}>
                      <span className="flex items-center gap-3">
                        <Avatar>{initials(patient.name)}</Avatar>
                        <span className="grid">
                          <strong>{patient.name}</strong>
                          <small className="text-ink-soft">{patient.hhId}</small>
                        </span>
                      </span>
                    </td>
                    <td className={tbl.td}>{patient.phone || '—'}</td>
                    <td className={tbl.td}>{patient.email || '—'}</td>
                    <td className={cx(tbl.td, tbl.actions, 'pr-6 align-middle')}>
                      <span className="inline-flex flex-wrap items-center justify-end gap-3 max-md:justify-start">
                        <Link
                          className={buttonClass('outline', 'h-11 px-4.5 text-[0.875rem] font-bold whitespace-nowrap')}
                          href={`/doctor/patients/${patient.id}`}
                        >
                          <EyeIcon width={18} height={18} />
                          View Patient
                        </Link>
                        <Button
                          variant="primary"
                          className="h-11 px-4.5 text-[0.875rem] whitespace-nowrap"
                          onClick={() => openConsultation(patient)}
                        >
                          <PlusIcon width={18} height={18} />
                          New Consultation
                        </Button>
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <EmptyState icon={SearchIcon}>
            <p>{query.trim() ? 'No patients match your search.' : 'No patients are assigned to you yet.'}</p>
          </EmptyState>
        )}
      </Panel>
      {consultation.key > 0 && (
        <ConsultationModal
          key={consultation.key}
          open={consultation.open}
          patient={consultation.patient}
          onClose={() => setConsultation((current) => ({ ...current, open: false }))}
          onSaved={(message) => toast(message)}
        />
      )}
    </div>
  )
}
