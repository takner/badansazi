import type { Core, Equipment, LoadType, DumbbellEntryMode } from '../app/src/core/contract'

export function loadEntry(type: LoadType, count: number, mode: DumbbellEntryMode, grams: number,
  fromDisplay: boolean, gear?: Equipment): { display: number; stored: number; nearest: number | null; high: boolean }
export type Row = Record<string, string | number | null>
export interface Change { painSet?: number; table: string; key: string; row: Row | null }
export interface Transaction { id: string; at: string; changes: Change[] }
export interface OutboxEntry extends Transaction { index: number }
export interface RestoreReceipt { id: string; revision: string }
export interface Metadata {
  revision: number
  ready: boolean
  owner: string | null
  reset?: boolean
  serverSession?: number | null
  restoreRevision?: string
  lastRestore?: string
  restoreDropped?: boolean
  receipt?: RestoreReceipt | null
  painStops?: Record<string,string>
  lastId: number
  cursor: number
  deviceId: string
  deviceNumber: number
}
export interface PersistencePort {
  load(): Promise<{ rows: Change[]; outbox: OutboxEntry[]; meta?: Metadata }>
  commit(batch: {
    changes: Change[]
    meta: Metadata
    append: OutboxEntry | null
    remove?: number[]
    replace?: OutboxEntry[]
  }): Promise<void>
  close?(): void
}
export interface SyncRequest {
  restore?: RestoreReceipt
  deviceId: string
  schema: 7
  guarded?: boolean
  upload?: {id: string; part: number; total: number}
  cursor: number
  transactions: Transaction[]
}
export interface SyncResponse {
  lastRestore?: string
  applied: string[]
  rebase?: boolean
  staged?: boolean
  restoreRevision?: string
  cursor: number
  more: boolean
  changes: (Change & { seq: number; deviceId: string; receipt?: string })[]
}
export function indexedDBPort(name?: string): Promise<PersistencePort>
export function createCore(options?: {
  port?: PersistencePort | Promise<PersistencePort>
  transport?: (body: SyncRequest) => Promise<{ status: number; data: SyncResponse | null; resetCursor?: boolean }>
  afterLogin?: boolean
  autoSync?: boolean
  zone?: string
  now?: () => string
  deviceId?: string
  deviceNumber?: number
}): Promise<Core & { close(): Promise<void> }>
