import { createFake, type Scenario } from './fake'
import type { Core, CoreState } from './contract'

// Retain the supplied synthetic snapshots across a page restart. This is scoped
// to the fake. W1's own database commits real rows and its outbox atomically.
const database = 'body-demo-v1'
let connection: IDBDatabase | undefined
export async function clearDemo() {
  connection?.close()
  await new Promise<void>((resolve, reject) => {
    const request = indexedDB.deleteDatabase(database)
    request.onsuccess = () => resolve()
    request.onerror = () => reject(request.error)
    request.onblocked = () => reject(new Error())
  })
}
export async function demo(scene: Scenario = 'home'): Promise<Core> {
  const fake = createFake(scene)
  const db = await new Promise<IDBDatabase>((resolve, reject) => {
    const open = indexedDB.open(database)
    open.onupgradeneeded = () => open.result.createObjectStore('snapshots')
    open.onerror = () => reject(open.error)
    open.onsuccess = () => resolve(open.result)
  })
  connection = db
  db.onversionchange = () => db.close()
  function transaction(next?: CoreState) {
    return new Promise<CoreState>((resolve, reject) => {
      const tx = db.transaction('snapshots', 'readwrite')
      const store = tx.objectStore('snapshots')
      if (next) store.put(next, 'latest')
      const read = store.get('latest')
      tx.oncomplete = () => resolve(read.result ?? fake.getState())
      tx.onabort = () => reject(tx.error)
    })
  }
  let state = await transaction()
  const listeners = new Set<(s: CoreState) => void>()
  return {
    subscribe(listener) {
      listeners.add(listener)
      listener(state)
      return () => listeners.delete(listener)
    },
    getState: () => state,
    async dispatch(command) {
      const before = fake.getState()
      const result = await fake.dispatch(command)
      if (before !== fake.getState()) {
        state = await transaction(fake.getState())
        listeners.forEach((fn) => fn(state))
      }
      return result
    },
  }
}
