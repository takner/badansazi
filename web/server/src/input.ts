import type { IncomingMessage } from 'node:http'

export class HttpError extends Error {
  constructor(readonly status: number, code: string) { super(code) }
}

export function check(ok: unknown, status = 400, code = 'invalid'): asserts ok {
  if (!ok) throw new HttpError(status, code)
}

export type Fields = Record<string, unknown>
export function object(value: unknown): Fields {
  check(value && typeof value === 'object' && !Array.isArray(value))
  return value as Fields
}
export function string(value: unknown, limit = 256): string {
  check(typeof value === 'string' && value.length > 0 && value.length <= limit &&
    value.isWellFormed() && !value.includes('\0'))
  return value
}
export function timestamp(value: unknown): number {
  if (typeof value === 'string') {
    check(/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d+)?Z$/.test(value))
    value = Date.parse(value)
  }
  check(typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 && value <= 8.64e15)
  return value
}

function validate(value: unknown, depth = 0) {
  check(depth <= 12)
  if (value && typeof value === 'object') {
    for (const key of Object.keys(value)) {
      check(key !== '__proto__' && key !== 'prototype' && key !== 'constructor')
      validate((value as Fields)[key], depth + 1)
    }
  }
}

export async function body(req: IncomingMessage, limit: number): Promise<Fields> {
  check(!req.headers['content-encoding'], 415, 'encoding')
  check(Number(req.headers['content-length'] ?? 0) <= limit, 413, 'too_large')
  const chunks: Buffer[] = []
  let bytes = 0
  for await (const chunk of req.iterator({ destroyOnReturn: false })) {
    bytes += chunk.length
    check(bytes <= limit, 413, 'too_large')
    chunks.push(chunk)
  }
  if (!bytes) return {}
  check(/^application\/json(?:\s*;\s*charset=utf-8)?$/i.test(req.headers['content-type'] ?? ''), 415, 'json_required')
  try {
    // No recursive JSON.parse reviver. Walk at most 12 levels before any stringify.
    const parsed: unknown = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(Buffer.concat(chunks)))
    validate(parsed)
    return object(parsed)
  } catch {
    throw new HttpError(400, 'invalid')
  }
}
