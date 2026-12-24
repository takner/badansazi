// A port can replace IndexedDB in tests. A stale tab cannot overwrite a newer commit.
export async function indexedDBPort(name = 'training') {
  const db = await new Promise((resolve, reject) => {
    const open = indexedDB.open(name, 1)
    open.onupgradeneeded = () => {
      for (const store of ['rows', 'outbox', 'meta']) open.result.createObjectStore(store)
    }
    open.onerror = () => reject(open.error)
    open.onsuccess = () => resolve(open.result)
  })
  db.onversionchange = () => db.close()
  const stores = ['rows', 'outbox', 'meta']
  return {
    close: () => db.close(),
    load() {
      return new Promise((resolve, reject) => {
        const tx = db.transaction(stores)
        const rows = tx.objectStore('rows').getAll()
        const pending = tx.objectStore('outbox').getAll()
        const meta = tx.objectStore('meta').get(1)
        tx.onabort = () => reject(tx.error)
        tx.oncomplete = () => resolve({ rows: rows.result, outbox: pending.result, meta: meta.result })
      })
    },
    commit({ changes, meta, append, remove = [], replace = [] }) {
      return new Promise((resolve, reject) => {
        const tx = db.transaction(stores, 'readwrite', { durability: 'strict' })
        tx.onabort = () => reject(tx.error ?? new Error('Stale revision'))
        tx.oncomplete = () => resolve()
        const metadata = tx.objectStore('meta')
        const revision = metadata.get(1)
        revision.onsuccess = () => {
          try {
            if ((revision.result?.revision ?? 0) !== meta.revision - 1) return tx.abort()
            const rows = tx.objectStore('rows')
            for (const change of changes) {
              const key = [change.table, change.key]
              if (change.row === null) rows.delete(key)
              else rows.put(change, key)
            }
            const outbox = tx.objectStore('outbox')
            for (const index of remove) outbox.delete(index)
            for (const entry of replace) outbox.put(entry, entry.index)
            if (append) outbox.add(append, append.index)
            metadata.put(meta, 1)
          } catch { tx.abort() }
        }
      })
    },
  }
}
