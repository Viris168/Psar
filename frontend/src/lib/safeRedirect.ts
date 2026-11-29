/** A `next` URL is followed only when it's a path inside this app (no "//evil.com", no "https://…"). */
export function safeNext(next: string | null | undefined): string | null {
  if (!next || !next.startsWith('/') || next.startsWith('//') || next.startsWith('/\\')) return null
  return next
}
