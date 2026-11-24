import Footer from '../../components/Footer.jsx'
import Header from '../../components/Header.jsx'

export default function PublicLayout({ children }) {
  return (
    <div className="flex min-h-screen flex-col">
      <Header />
      <main className="flex-1">{children}</main>
      <Footer />
    </div>
  )
}
