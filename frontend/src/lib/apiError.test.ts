import { AxiosError, AxiosHeaders } from 'axios'
import { describe, expect, it } from 'vitest'
import { apiErrorMessage, parseApiError } from '@/lib/apiError'

function axiosError(status: number, data: unknown): AxiosError {
  const config = { headers: new AxiosHeaders() }
  return new AxiosError('Request failed', 'ERR_BAD_REQUEST', config, null, {
    status,
    statusText: '',
    data,
    headers: {},
    config,
  })
}

describe('parseApiError', () => {
  it('reads the backend ErrorResponse: message, code and field errors', () => {
    const error = axiosError(400, {
      code: 'VALIDATION_FAILED',
      message: 'Request validation failed',
      details: { email: 'must be a well-formed email address' },
      timestamp: '2026-11-29T08:00:00Z',
    })
    expect(parseApiError(error)).toEqual({
      status: 400,
      code: 'VALIDATION_FAILED',
      message: 'Request validation failed',
      fieldErrors: { email: 'must be a well-formed email address' },
    })
  })

  it('has no message when the body is not an ErrorResponse (e.g. a proxy page)', () => {
    expect(parseApiError(axiosError(502, '<html>Bad gateway</html>'))).toEqual({ status: 502, message: null, fieldErrors: {} })
  })

  it('handles errors without a response and non-axios errors', () => {
    expect(parseApiError(new AxiosError('Network Error', 'ERR_NETWORK')).status).toBeUndefined()
    expect(parseApiError(new Error('boom'))).toEqual({ message: null, fieldErrors: {} })
  })
})

describe('apiErrorMessage', () => {
  it('prefers the backend message, else the fallback', () => {
    expect(apiErrorMessage(axiosError(409, { code: 'X', message: 'Out of stock', details: {} }), 'fallback')).toBe('Out of stock')
    expect(apiErrorMessage(new Error('boom'), 'fallback')).toBe('fallback')
  })
})
