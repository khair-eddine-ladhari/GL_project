import RequireRole from '../../components/RequireRole.jsx'
import AdminLayout from '../../admin/AdminLayout.jsx'

export default function Layout({ children }) {
  return (
    <RequireRole role="admin">
      <AdminLayout>{children}</AdminLayout>
    </RequireRole>
  )
}
