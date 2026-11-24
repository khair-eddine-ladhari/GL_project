/** @type {import('next').NextConfig} */
const nextConfig = {
  // Stops Next from guessing the root when another lockfile exists higher up.
  turbopack: { root: import.meta.dirname },
}

export default nextConfig
