// Forwards /api/* to the Java backend (HospitalServer).
// Set API_URL to point at another backend; it is read when the server runs, not at build time.

const FORWARD = ['accept', 'authorization', 'content-type', 'cookie']
const RETURN = ['cache-control', 'content-type', 'location', 'www-authenticate']

async function proxy(request) {
  const { pathname, search } = new URL(request.url)
  const target = new URL(process.env.API_URL || 'http://localhost:8080')
  target.pathname = pathname
  target.search = search

  const headers = new Headers()
  for (const name of FORWARD) {
    const value = request.headers.get(name)
    if (value) headers.set(name, value)
  }
  const hasBody = request.method !== 'GET' && request.method !== 'HEAD'

  try {
    const body = hasBody ? await request.arrayBuffer() : undefined
    const upstream = await fetch(target, { method: request.method, headers, body, cache: 'no-store', redirect: 'manual' })
    const out = new Headers()
    for (const name of RETURN) {
      const value = upstream.headers.get(name)
      if (value) out.set(name, value)
    }
    for (const cookie of upstream.headers.getSetCookie()) out.append('set-cookie', cookie)
    return new Response(upstream.body, { status: upstream.status, headers: out })
  } catch {
    return Response.json({ error: 'The backend is not running.' }, { status: 502 })
  }
}

export { proxy as GET, proxy as POST, proxy as PUT, proxy as PATCH, proxy as DELETE, proxy as HEAD, proxy as OPTIONS }
