export const fa = (value: string | number) =>
  String(value).replace(/[0-9٠-٩]/g, (d) => '۰۱۲۳۴۵۶۷۸۹'[d.charCodeAt(0) & 15])
export const ascii = (value: string) =>
  value
    .trim()
    .replace(/[۰-۹٠-٩]/g, (c) => String(c.charCodeAt(0) & 15))
    .replace(/[٫،,\/]/g, '.')
    .replace(/[−–—]/g, '-')

function integer(text: string) {
  const value = Number(text)
  return Number.isSafeInteger(value) && Math.abs(value) <= 2147483647 ? value : null
}
export function grams(raw: string) {
  const text = ascii(raw)
  if (!/^-?(?:\d+|\d*\.\d{1,3})$/.test(text)) return null
  const [whole, fraction = ''] = text.split('.')
  return integer(whole + fraction.padEnd(3, '0'))
}
export function count(raw: string) {
  const text = ascii(raw)
  return /^\d+$/.test(text) ? integer(text) : null
}
export const kg = (g: number | null) => (g == null ? '' : fa(g / 1000).replace('.', '٫'))
export const secondsLeft = (endsAt: string, now = Date.now()) =>
  Math.max(0, Math.ceil((Date.parse(endsAt) - now) / 1000))
export const clock = (seconds: number) =>
  fa([Math.floor(seconds / 60), seconds % 60].map((n) => String(n).padStart(2, '0')).join(':'))
export const date = (iso: string) =>
  new Intl.DateTimeFormat('fa-IR', {
    dateStyle: 'medium',
    timeZone: /^\d{4}-\d{2}-\d{2}$/.test(iso) ? 'UTC' : undefined,
  }).format(new Date(iso))
export const today = () => new Intl.DateTimeFormat('sv-SE').format(new Date())

export const minutes = (start: string, end: string) =>
  Math.max(0, Math.round((Date.parse(end) - Date.parse(start)) / 60000))
