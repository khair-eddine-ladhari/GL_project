'use client'

import { useEffect } from 'react'
import { useRouter } from 'next/navigation'
import { MotionConfig } from 'motion/react'

export default function Providers({ children }) {
  const router = useRouter()

  // api.js clears the session and fires this when the server rejects a token
  // (expired, revoked or account deactivated), so the UI returns to the login.
  useEffect(() => {
    const onUnauthorized = () => router.replace('/login')
    window.addEventListener('haven:unauthorized', onUnauthorized)
    return () => window.removeEventListener('haven:unauthorized', onUnauthorized)
  }, [router])

  // reducedMotion="user": Motion animations turn off when the OS asks for less motion.
  return <MotionConfig reducedMotion="user">{children}</MotionConfig>
}
