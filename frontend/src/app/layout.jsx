import { Nunito } from 'next/font/google'
import Providers from '../components/Providers.jsx'
import './globals.css'

// Downloaded at build time and served from this app.
const nunito = Nunito({ subsets: ['latin'], variable: '--font-nunito' })

export const metadata = {
  title: { default: 'Haven Hospital', template: '%s · Haven Hospital' },
  description: 'Visiting hours, directions, departments and contact details for Haven Hospital.',
  icons: { icon: '/favicon.svg' },
}

export default function RootLayout({ children }) {
  return (
    <html lang="en" className={nunito.variable} data-scroll-behavior="smooth">
      <body>
        <Providers>{children}</Providers>
      </body>
    </html>
  )
}
