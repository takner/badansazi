import { createCore } from '../../../core/index.mjs'
import { api } from '../api'
import type { Core } from './contract'

let instance: Awaited<ReturnType<typeof createCore>> | undefined
export async function openCore(afterLogin = false): Promise<Core> {
  if (import.meta.env.MODE === 'test') return (await import('../../tests/fixture')).fixture()
  instance = await createCore({ transport: api.sync, afterLogin })
  return instance
}

export async function eraseLocal() {
  await instance?.close()
  await new Promise<void>((resolve, reject) => {
    const request = indexedDB.deleteDatabase('training')
    request.onsuccess = () => resolve()
    request.onerror = () => reject(request.error)
    request.onblocked = () => reject(new DOMException('Storage in use', 'InvalidStateError'))
  })
}
