import type { Core } from './contract'
import { demo, clearDemo } from './demo'

// The two integration points to replace together when plugging in W1.
export async function openCore(): Promise<Core> {
  if (import.meta.env.MODE === 'test') return (await import('../../tests/fixture')).fixture()
  return demo()
}
export const eraseLocal = clearDemo
