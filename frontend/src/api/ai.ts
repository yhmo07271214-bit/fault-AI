import type { ParsedDocument, RecognitionResponse, VisionRecognitionResponse } from '../types/fault'

export async function recognizeSemantic(document: ParsedDocument): Promise<RecognitionResponse> {
  const response = await fetch('/api/ai/recognize', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ document }),
  })
  if (!response.ok) {
    const payload: unknown = await response.json().catch(() => null)
    const message = typeof payload === 'object' && payload !== null && 'message' in payload
      ? String(payload.message)
      : 'AI 识别失败，请稍后重试。'
    throw new Error(message)
  }
  return response.json() as Promise<RecognitionResponse>
}

export async function recognizeImage(file: File): Promise<VisionRecognitionResponse> {
  const body = new FormData(); body.append('file', file)
  const response = await fetch('/api/ai/recognize-image', { method: 'POST', body })
  if (!response.ok) {
    const payload: unknown = await response.json().catch(() => null)
    const message = typeof payload === 'object' && payload !== null && 'message' in payload ? String(payload.message) : 'AI 图片识别失败，请稍后重试。'
    throw new Error(message)
  }
  return response.json() as Promise<VisionRecognitionResponse>
}
