import Link from 'next/link'

export const metadata = { title: 'Page not found' }

export default function NotFound() {
  return (
    <main className="grid min-h-screen place-items-center bg-canvas p-6 text-center">
      <div className="grid gap-4">
        <h1 className="text-2xl font-extrabold">Page not found</h1>
        <p className="text-ink-soft">This page does not exist or has moved.</p>
        <Link href="/" className="justify-self-center rounded-full bg-primary px-5 py-2.5 font-bold text-white hover:bg-primary-dark">
          Back to homepage
        </Link>
      </div>
    </main>
  )
}
