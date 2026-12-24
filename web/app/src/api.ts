import type { SyncRequest, SyncResponse } from '../../core/index.mjs'
export class HttpError extends Error {
  status: number
  constructor(
    status: number,
    readonly resetCursor = false,
    readonly setupRequired = false,
  ) {
    super()
    this.status = status
  }
}
async function request(path: string, method = 'GET', data?: unknown) {
  const response = await fetch('/api/' + path, {
    method,
    cache: 'no-store',
    mode: 'same-origin',
    credentials: 'same-origin',
    redirect: 'error',
    signal: AbortSignal.timeout(15000),
    ...(data === undefined
      ? {}
      : { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) }),
  })
  if (!response.ok) {
    const code =
      response.status === 409 || response.status === 503
        ? (await response.json().catch(() => null))?.error
        : null
    throw new HttpError(response.status, code === 'reset_cursor', code === 'not_set_up')
  }
  return response
}
async function revoke(path: string, method: string, data?: unknown) {
  try {
    await request(path, method, data)
  } catch (error) {
    // An expired login is already revoked. Still lock the offline view.
    if (!(error instanceof HttpError && error.status === 401)) throw error
  }
}
export const api = {
  me: async (): Promise<{ vapidPublicKey?: string; authenticated?: boolean }> => (await request('me')).json(),
  login: (password: string) => request('login', 'POST', { password }),
  logout: () => revoke('logout', 'POST'),
  erase: (password: string) => request('erase', 'POST', { password }),
  async sync(
    page: SyncRequest,
  ): Promise<{ status: number; data: SyncResponse | null; resetCursor?: boolean }> {
    try {
      const response = await request('sync', 'POST', page)
      return { status: response.status, data: await response.json() }
    } catch (error) {
      if (error instanceof HttpError)
        return { status: error.status, data: null, resetCursor: error.resetCursor }
      throw error
    }
  },
  timer: (endsAt: string | null) =>
    endsAt ? request('timer', 'PUT', { endsAt }) : request('timer', 'DELETE'),
  subscribe: (sub: PushSubscription) => request('push/subscription', 'POST', sub.toJSON()),
  unsubscribe: (endpoint: string) => revoke('push/subscription', 'DELETE', { endpoint }),
  async download() {
    const response = await request('export')
    const file = await response.blob()
    JSON.parse(await file.text())
    const link = document.createElement('a')
    link.href = URL.createObjectURL(file)
    link.download = 'badansazi.json'
    link.click()
    setTimeout(() => URL.revokeObjectURL(link.href), 60000)
    return response.headers.get('X-Restore-Revision')
  },
}
