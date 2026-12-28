export async function requestWithCsrf(
  path: string,
  {
    method = 'POST',
    body,
  }: { method?: 'POST' | 'DELETE'; body?: URLSearchParams } = {},
) {
  const response = await fetch('/api/csrf')
  if (!response.ok) throw new Error('Could not start a secure request')

  const csrf: unknown = await response.json()
  if (
    typeof csrf !== 'object' ||
    csrf === null ||
    !('headerName' in csrf) ||
    typeof csrf.headerName !== 'string' ||
    !('token' in csrf) ||
    typeof csrf.token !== 'string'
  ) {
    throw new Error('Invalid CSRF response')
  }
  return fetch(path, {
    method,
    headers: { [csrf.headerName]: csrf.token },
    body,
  })
}
