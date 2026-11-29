import { isAxiosError } from 'axios'
import type { ErrorResponse } from '@/types/api'

export interface ApiError {
  /** HTTP status; undefined = no response (network down, CORS, timeout) */
  status?: number
  /** Backend error code, e.g. VALIDATION_FAILED, INVALID_STATUS */
  code?: string
  /** The backend's message, or null when there is none (show your own fallback) */
  message: string | null
  /** Field → message from ErrorResponse.details, shown next to the field */
  fieldErrors: Record<string, string>
}

function isErrorResponse(body: unknown): body is ErrorResponse {
  return typeof body === 'object' && body !== null && typeof (body as ErrorResponse).message === 'string'
}

/** Turns anything a request threw into the backend's ErrorResponse parts. */
export function parseApiError(error: unknown): ApiError {
  if (isAxiosError(error)) {
    const body: unknown = error.response?.data
    if (isErrorResponse(body)) {
      return { status: error.response?.status, code: body.code, message: body.message, fieldErrors: body.details ?? {} }
    }
    return { status: error.response?.status, message: null, fieldErrors: {} }
  }
  return { message: null, fieldErrors: {} }
}

/** The message to show for a failed request: the backend's, else {@code fallback}. */
export function apiErrorMessage(error: unknown, fallback: string): string {
  return parseApiError(error).message ?? fallback
}
