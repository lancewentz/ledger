import { isRouteErrorResponse, Link, useRouteError } from 'react-router'

export function NotFoundPage({ message = "This page doesn't exist, or you don't have access to it." }: { message?: string }) {
  return (
    <div className="py-16 text-center">
      <h1 className="text-xl font-semibold text-slate-900">Not found</h1>
      <p className="mt-2 text-sm text-slate-600">{message}</p>
      <Link to="/" className="mt-4 inline-block text-sm font-medium text-teal-700 hover:underline">
        Go to the start page
      </Link>
    </div>
  )
}

export function RouteError() {
  const error = useRouteError()
  const text = isRouteErrorResponse(error)
    ? `${error.status} ${error.statusText}`
    : error instanceof Error
      ? error.message
      : 'Unknown error'
  return (
    <div className="mx-auto max-w-lg py-16 text-center">
      <h1 className="text-xl font-semibold text-slate-900">Something went wrong</h1>
      <p className="mt-2 text-sm break-words text-slate-600">{text}</p>
      <a href="/" className="mt-4 inline-block text-sm font-medium text-teal-700 hover:underline">
        Reload the app
      </a>
    </div>
  )
}
