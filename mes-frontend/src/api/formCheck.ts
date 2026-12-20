import request from './index'

const AI_BASE_URL = import.meta.env.VITE_AI_SERVICE_URL || '/ai'

export interface FormCheckRequestPayload {
  entity_type: string
  data: Record<string, any>
  context?: Record<string, any>
  locale?: string
  use_ai_review?: boolean
}

export function checkFormWithAi(payload: FormCheckRequestPayload): Promise<any> {
  return request({
    url: `${AI_BASE_URL}/api/v1/form-check/run`,
    method: 'post',
    data: payload,
    timeout: 90000,
  })
}
