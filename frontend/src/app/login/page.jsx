import StaffLogin from '../../views/StaffLogin.jsx'

export const metadata = { title: 'Staff login' }

// RequireRole sends people here with ?role= and ?from=.
export default async function Page({ searchParams }) {
  const { from, role } = await searchParams
  return <StaffLogin from={typeof from === 'string' ? from : undefined} initialRole={role} />
}
