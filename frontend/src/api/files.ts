import type { UploadedFile } from '../types/fault'

export async function uploadWord(file: File): Promise<UploadedFile> {
  const body = new FormData()
  body.append('file', file)

  const response = await fetch('/api/files/upload', { method: 'POST', body })
  if (!response.ok) {
    const payload: unknown = await response.json().catch(() => null)
    const message = typeof payload === 'object' && payload !== null && 'message' in payload
      ? String(payload.message)
      : '上传失败，请稍后重试。'
    throw new Error(message)
  }
  return response.json() as Promise<UploadedFile>
}
