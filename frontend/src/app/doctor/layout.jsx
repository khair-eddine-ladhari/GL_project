import RequireRole from '../../components/RequireRole.jsx'
import DoctorLayout from '../../doctor/DoctorLayout.jsx'

export default function Layout({ children }) {
  return (
    <RequireRole role="doctor">
      <DoctorLayout>{children}</DoctorLayout>
    </RequireRole>
  )
}
