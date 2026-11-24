'use client'

import { useEffect, useSyncExternalStore } from 'react'
import { usePathname, useRouter } from 'next/navigation'
import { getSession } from '../services/auth.js'
import PageLoader from './PageLoader.jsx'

const subscribe = () => () => {}
const currentRole = () => getSession()?.role ?? null

// Sends people to the staff login unless they are signed in with `role`.
// The session is in browser storage, so the server renders only the loader.
// The backend repeats this check on every request, so hiding a page is never
// the only protection.
export default function RequireRole({ role, children }) {
  const router = useRouter()
  const pathname = usePathname()
  const actual = useSyncExternalStore(subscribe, currentRole, () => undefined)

  useEffect(() => {
    if (actual === undefined || actual === role || pathname === '/login') return
    router.replace(`/login?role=${role}&from=${encodeURIComponent(pathname)}`)
  }, [actual, role, pathname, router])

  return actual === role ? children : <PageLoader />
}
