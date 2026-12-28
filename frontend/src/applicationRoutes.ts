export function isApplicationPath(path: string) {
  return path === '/app' || path.startsWith('/app/')
}

export function returnDestination(search: string) {
  const target = new URLSearchParams(search).get('returnTo')
  if (
    !target ||
    !target.startsWith('/') ||
    target.startsWith('//') ||
    target.includes('\\') ||
    Array.from(target).some((character) => character.charCodeAt(0) < 32)
  ) {
    return '/app'
  }

  const destination = new URL(target, window.location.origin)
  if (
    destination.origin !== window.location.origin ||
    !isApplicationPath(destination.pathname)
  ) {
    return '/app'
  }
  return destination.pathname + destination.search
}
