export class HttpError extends Error {
  status: number
  constructor(status: number) {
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
  if (!response.ok) throw new HttpError(response.status)
  return response
}
type Change = { table: string; key: unknown; row: unknown | null }
type Pull = {
  deviceId: string
  schema: number
  cursor: number
  transactions: { id: string; at: string; changes: Change[] }[]
}
type Page = {
  applied: string[]
  cursor: number
  more: boolean
  changes: (Change & { seq: number; deviceId: string })[]
}
export const api = {
  me: async (): Promise<{ vapidPublicKey?: string; authenticated?: boolean }> => (await request('me')).json(),
  login: (password: string) => request('login', 'POST', { password }),
  logout: () => request('logout', 'POST'),
  erase: (password: string) => request('erase', 'POST', { password }),
  // W1 owns the cursor, transaction boundaries, initial pull and retries.
  sync: async (page: Pull): Promise<Page> => (await request('sync', 'POST', page)).json(),
  timer: (endsAt: string | null) =>
    endsAt ? request('timer', 'PUT', { endsAt }) : request('timer', 'DELETE'),
  subscribe: (sub: PushSubscription) => request('push/subscription', 'POST', sub.toJSON()),
  unsubscribe: (endpoint: string) => request('push/subscription', 'DELETE', { endpoint }),
  async download() {
    const file = await (await request('export')).blob()
    JSON.parse(await file.text())
    const link = document.createElement('a')
    link.href = URL.createObjectURL(file)
    link.download = 'badansazi.json'
    link.click()
    setTimeout(() => URL.revokeObjectURL(link.href), 60000)
  },
}
