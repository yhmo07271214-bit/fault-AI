import type { ParsedDocument } from '../types/fault'

export async function parseWord(file: File): Promise<ParsedDocument> {
  const body = new FormData()
  body.append('file', file)
  const response = await fetch('/api/documents/parse', { method: 'POST', body })
  if (!response.ok) {
    const payload: unknown = await response.json().catch(() => null)
    const message = typeof payload === 'object' && payload !== null && 'message' in payload
      ? String(payload.message)
      : '文档解析失败，请稍后重试。'
    throw new Error(message)
  }
  return response.json() as Promise<ParsedDocument>
}
