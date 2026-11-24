export default function PageLoader() {
  return (
    <div className="grid min-h-screen place-items-center bg-canvas" role="status" aria-label="Loading">
      <span className="size-9 animate-spin rounded-full border-4 border-primary-soft border-t-primary" />
    </div>
  )
}
