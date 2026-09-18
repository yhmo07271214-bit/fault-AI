import type { FaultIsolationDraft, FaultXmlCompileResponse } from '../types/fault'

export async function compileFaultXml(draft: FaultIsolationDraft): Promise<FaultXmlCompileResponse> {
  const response = await fetch('/api/fault/xml', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ draft }),
  })
  if (!response.ok) {
    const payload: unknown = await response.json().catch(() => null)
    const message = typeof payload === 'object' && payload !== null && 'message' in payload ? String(payload.message) : '最终 XML 生成失败，请稍后重试。'
    throw new Error(message)
  }
  return response.json() as Promise<FaultXmlCompileResponse>
}
