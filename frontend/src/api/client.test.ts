import { AxiosError, AxiosHeaders, type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api } from '@/api/client'
import { clearAuth, getAccessToken, getAuthState, saveTokens } from '@/lib/auth'

type Handler = (config: InternalAxiosRequestConfig) => { status: number; data?: unknown }

/** A fake server: every request goes to `handler` (no network). */
function serve(handler: Handler) {
  const calls: InternalAxiosRequestConfig[] = []
  const adapter: AxiosAdapter = async (config) => {
    calls.push(config)
    const { status, data } = handler(config)
    const response = { status, statusText: '', data, headers: {}, config }
    if (status >= 400) {
      throw new AxiosError(`HTTP ${status}`, 'ERR_BAD_REQUEST', config, null, response)
    }
    return response
  }
  api.defaults.adapter = adapter
  return calls
}

const auth = (config: InternalAxiosRequestConfig) => AxiosHeaders.from(config.headers).get('Authorization')

describe('api client: 401 → refresh once → retry', () => {
  const originalAdapter = api.defaults.adapter

  beforeEach(() => {
    saveTokens({ accessToken: 'old-access', refreshToken: 'refresh-1', tokenType: 'Bearer', expiresIn: 900 })
  })

  afterEach(() => {
    api.defaults.adapter = originalAdapter
    clearAuth()
  })

  it('refreshes once for concurrent 401s and retries each request with the new token', async () => {
    const calls = serve((config) => {
      if (config.url === '/auth/refresh') {
        return { status: 200, data: { accessToken: 'new-access', refreshToken: 'refresh-2', tokenType: 'Bearer', expiresIn: 900 } }
      }
      return auth(config) === 'Bearer new-access' ? { status: 200, data: { url: config.url } } : { status: 401 }
    })

    const [cart, me] = await Promise.all([api.get('/cart'), api.get('/me')])

    expect(cart.data).toEqual({ url: '/cart' })
    expect(me.data).toEqual({ url: '/me' })
    expect(calls.filter((call) => call.url === '/auth/refresh')).toHaveLength(1)
    expect(JSON.parse(calls.find((call) => call.url === '/auth/refresh')!.data as string)).toEqual({ refreshToken: 'refresh-1' })
    expect(getAccessToken()).toBe('new-access')
    expect(localStorage.getItem('psar.refreshToken')).toBe('refresh-2')
  })

  it('logs out when the refresh fails, without retrying again', async () => {
    const calls = serve(() => ({ status: 401 }))

    await expect(api.get('/me')).rejects.toMatchObject({ response: { status: 401 } })

    expect(calls.map((call) => call.url)).toEqual(['/me', '/auth/refresh'])
    expect(getAuthState().status).toBe('anonymous')
    expect(getAccessToken()).toBeNull()
    expect(localStorage.getItem('psar.refreshToken')).toBeNull()
  })

  it('does not refresh for a failed login', async () => {
    const calls = serve(() => ({ status: 401, data: { code: 'INVALID_CREDENTIALS', message: 'Invalid email or password', details: {} } }))

    await expect(api.post('/auth/login', {}, { skipAuthRefresh: true })).rejects.toBeInstanceOf(AxiosError)

    expect(calls).toHaveLength(1)
  })

  it('retries a request at most once', async () => {
    const refresh = vi.fn(() => ({ status: 200, data: { accessToken: 'new-access', refreshToken: 'refresh-2', tokenType: 'Bearer', expiresIn: 900 } }))
    const calls = serve((config) => (config.url === '/auth/refresh' ? refresh() : { status: 401 }))

    await expect(api.get('/admin/orders')).rejects.toMatchObject({ response: { status: 401 } })

    expect(refresh).toHaveBeenCalledTimes(1)
    expect(calls.filter((call) => call.url === '/admin/orders')).toHaveLength(2)
  })
})
