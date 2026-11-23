
import { useEffect, useRef, useState } from 'react'

const API_URL = import.meta.env.VITE_AI_API_URL || 'http://127.0.0.1:8000'

export default function Chatbot() {
  const [isOpen, setIsOpen] = useState(false)
  const [message, setMessage] = useState('')
  const [messages, setMessages] = useState([
    {
      role: 'assistant',
      text: 'Hello! I am your hospital assistant. How can I help you today?',
    },
  ])
  const [loading, setLoading] = useState(false)

  const messagesEndRef = useRef(null)

  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' })
  }, [messages, loading, isOpen])

  async function sendMessage(e) {
    e.preventDefault()

    const question = message.trim()
    if (!question || loading) return

    setMessages((previous) => [
      ...previous,
      { role: 'user', text: question },
    ])
    setMessage('')
    setLoading(true)

    try {
      const response = await fetch(`${API_URL}/api/chat`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({ message: question }),
      })

      if (!response.ok) {
        throw new Error(`Request failed: ${response.status}`)
      }

      const data = await response.json()

      setMessages((previous) => [
        ...previous,
        {
          role: 'assistant',
          text: data.response || 'Sorry, I could not generate an answer.',
        },
      ])
    } catch (error) {
      console.error('Chatbot error:', error)

      setMessages((previous) => [
        ...previous,
        {
          role: 'assistant',
          text: 'Sorry, the hospital assistant is temporarily unavailable. Please try again later or contact reception.',
        },
      ])
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="fixed bottom-5 right-5 z-[200] flex flex-col items-end gap-3">
      {isOpen && (
        <section
          className="flex h-[min(520px,75vh)] w-[min(370px,calc(100vw-32px))] flex-col overflow-hidden rounded-2xl border border-line bg-white shadow-2xl"
          aria-label="Hospital chatbot"
        >
          {/* Header */}
          <div className="flex items-center justify-between bg-primary px-4 py-4 text-white">
            <div>
              <h2 className="font-bold">Hospital Assistant</h2>
              <p className="text-xs text-white/80">
                Ask us about hospital services
              </p>
            </div>

            <button
              type="button"
              onClick={() => setIsOpen(false)}
              aria-label="Close chatbot"
              className="rounded-lg px-3 py-1 text-xl hover:bg-white/15"
            >
              ×
            </button>
          </div>

          {/* Messages */}
          <div
            className="flex-1 space-y-3 overflow-y-auto bg-slate-50 p-4"
            aria-live="polite"
          >
            {messages.map((item, index) => (
              <div
                key={index}
                className={`flex ${
                  item.role === 'user' ? 'justify-end' : 'justify-start'
                }`}
              >
                <div
                  className={`max-w-[85%] whitespace-pre-wrap rounded-2xl px-3.5 py-2.5 text-sm leading-relaxed ${
                    item.role === 'user'
                      ? 'rounded-br-sm bg-primary text-white'
                      : 'rounded-bl-sm border border-slate-200 bg-white text-slate-800'
                  }`}
                >
                  {item.text}
                </div>
              </div>
            ))}

            {loading && (
              <div className="text-sm text-slate-500" role="status">
                Assistant is thinking...
              </div>
            )}

            <div ref={messagesEndRef} />
          </div>

          {/* Input */}
          <form
            onSubmit={sendMessage}
            className="flex gap-2 border-t border-line bg-white p-3"
          >
            <input
              value={message}
              onChange={(e) => setMessage(e.target.value)}
              placeholder="Ask a question..."
              disabled={loading}
              aria-label="Your question"
              className="min-w-0 flex-1 rounded-xl border border-slate-200 px-3 py-2 text-sm outline-none focus:border-primary"
            />

            <button
              type="submit"
              disabled={!message.trim() || loading}
              className="rounded-xl bg-primary px-4 py-2 text-sm font-bold text-white transition hover:bg-primary-dark disabled:cursor-not-allowed disabled:opacity-50"
            >
              Send
            </button>
          </form>

          <p className="bg-white px-3 pb-2 text-center text-[10px] text-slate-400">
            General hospital information only. Not a medical diagnosis service.
          </p>
        </section>
      )}

      {/* Floating button */}
      <button
        type="button"
        onClick={() => setIsOpen((previous) => !previous)}
        aria-label={isOpen ? 'Close hospital assistant' : 'Open hospital assistant'}
        aria-expanded={isOpen}
        className="grid size-14 place-items-center rounded-full bg-primary text-2xl text-white shadow-lg transition hover:scale-105 hover:bg-primary-dark"
      >
        {isOpen ? '×' : '💬'}
      </button>
    </div>
  )
}
