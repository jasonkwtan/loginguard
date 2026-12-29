import { matchPath } from 'react-router'

export const applicationPath = '/app'

export function returnDestination(search: URLSearchParams) {
  const target = search.get('returnTo')
  if (
    !target ||
    !target.startsWith('/') ||
    target.startsWith('//') ||
    target.includes('\\') ||
    Array.from(target).some((character) => character.charCodeAt(0) < 32)
  ) {
    return applicationPath
  }

  // A fixed origin lets us parse and normalize root-relative URLs before routing.
  const origin = 'https://return.invalid'
  const destination = new URL(target, origin)
  if (
    destination.origin !== origin ||
    !matchPath(
      { path: `${applicationPath}/*`, caseSensitive: true },
      destination.pathname,
    )
  ) {
    return applicationPath
  }
  return destination.pathname + destination.search
}
