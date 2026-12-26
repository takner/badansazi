import { createCore } from '../../../core/index.mjs'
import { api } from '../api'
import type { Core } from './contract'

export async function openCore(afterLogin = false): Promise<Core> {
  if (import.meta.env.MODE === 'test') return (await import('../../tests/fixture')).fixture()
  return createCore({ transport: api.sync, afterLogin })
}

export async function eraseLocal(core: Core, blocked: () => void) {
  await core.close?.()
  await new Promise<void>((resolve, reject) => {
    const request = indexedDB.deleteDatabase('training')
    request.onsuccess = () => resolve()
    request.onerror = () => reject(request.error)
    request.onblocked = blocked
  })
}
