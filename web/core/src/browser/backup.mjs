import { unzipSync } from 'fflate'

function verify(ok, cause = 'CORRUPT') {
  if (!ok) throw new Error(cause)
}

const encode = text => new TextEncoder().encode(text)
const digest = async bytes => new Uint8Array(await crypto.subtle.digest('SHA-256', bytes))
const hex = bytes => Array.from(bytes, x => x.toString(16).padStart(2, '0')).join('')

// BackupCrypto v1. Verify the header before classifying a password error.
// WebCrypto authenticates every record including its delimiter and the complete header.
async function decrypt(file, password) {
  const input = new Uint8Array(file)
  const header = input.slice(0, 84)
  verify(header.length === 84 && hex(header.slice(0, 8)) === hex(encode('BSBAK001')))
  verify(hex(await digest(header.slice(0, 52))) === hex(header.slice(52)))
  verify(password.length, 'EMPTY_PASSWORD')
  const api = crypto.subtle
  const secret = await api.importKey('raw', encode(password), 'PBKDF2', false, ['deriveKey'])
  const master = await api.deriveKey({
    name: 'PBKDF2', salt: header.slice(8, 24), iterations: 600000, hash: 'SHA-256',
  }, secret, { name: 'HMAC', hash: 'SHA-256', length: 256 }, false, ['sign'])
  const subkey = async label => new Uint8Array(await api.sign('HMAC', master, encode(label)))
  const check = await subkey('bsbak-v1-check')
  let mismatch = 0
  for (let i = 0; i < 16; ++i) mismatch |= check[i] ^ header[36 + i]
  verify(!mismatch, 'WRONG_PASSWORD')
  const key = await api.importKey('raw', await subkey('bsbak-v1-encryption'), 'AES-GCM', false, ['decrypt'])
  const zip = new Uint8Array(input.length - header.length)
  const block = 65536 + 17
  for (let index = 0, pos = 84, at = 0; ; ++index, pos += block) {
    const encrypted = input.subarray(pos, pos + block)
    verify(encrypted.length >= 17)
    const iv = header.slice(24, 36)
    const view = new DataView(iv.buffer)
    view.setBigUint64(4, view.getBigUint64(4) ^ BigInt(index))
    const plain = new Uint8Array(await api.decrypt({ name: 'AES-GCM', iv, additionalData: header }, key, encrypted))
    const last = encrypted.length < block
    verify(plain.at(-1) === (last ? 2 : 1))
    zip.set(plain.subarray(0, -1), at)
    at += plain.length - 1
    if (last) return zip.subarray(0, at)
  }
}

export async function inspect(file, password, stage, sql, rows) {
  let raw
  try {
    const names = new Set()
    const entries = unzipSync(await decrypt(file, password), {
      filter({ name, originalSize }) {
        verify(/^(manifest\.json|data\/[A-Za-z]+\.json|photos\/[0-9]+)$/.test(name) && !names.has(name))
        if (name === 'manifest.json') verify(originalSize > 0 && originalSize <= 4194304)
        names.add(name)
        return true
      },
    })
    const decoder = new TextDecoder('utf-8', { fatal: true })
    const manifest = decoder.decode(entries['manifest.json'])
    const { sha256, schemaVersion } = JSON.parse(manifest)
    verify(schemaVersion <= 7, 'NEWER_SCHEMA')
    delete entries['manifest.json']
    verify(Object.keys(sha256).length === names.size - 1)
    for (const [name, bytes] of Object.entries(entries)) {
      verify(hex(await digest(bytes)) === sha256[name])
      if (name.startsWith('data/')) entries[name] = decoder.decode(bytes)
    }
    raw = new sql.Database()
    const info = stage(raw, manifest, entries)
    verify(!info.error, info.error)
    return { info, rows: rows(raw) }
  } catch (error) {
    return { error: ['EMPTY_PASSWORD', 'WRONG_PASSWORD', 'NEWER_SCHEMA'].includes(error.message)
      ? error.message : 'CORRUPT' }
  } finally { raw?.close() }
}
