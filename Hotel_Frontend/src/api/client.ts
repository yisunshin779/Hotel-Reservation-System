import axios from 'axios'
import { useAuth } from '../store/auth'
import { getApiErrorMessage } from './errors'

export class ApiError extends Error {
  status?: number
  code?: string
  constructor(message: string, status?: number, code?: string) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
  }
}

function normalizeApiBaseUrl(raw?: string) {
  const trimmed = raw?.trim().replace(/\/+$/, '') || ''
  if (!trimmed) return '/api'
  if (trimmed === '/api' || trimmed.endsWith('/api')) return trimmed
  if (/^https?:\/\//i.test(trimmed)) return trimmed + '/api'
  return trimmed
}

// Same-origin /api requests use Vite's proxy during local development.
// An explicit URL remains available for deployments with a separate API host.
export const api = axios.create({
  baseURL: normalizeApiBaseUrl(import.meta.env.VITE_API_BASE_URL),
  timeout: 60000,
})

api.interceptors.request.use((config) => {
  const token = useAuth.getState().token
  if (token && !config.headers.Authorization) config.headers.Authorization = `Bearer ${token}`
  return config
})

api.interceptors.response.use(
  (res) => res,
  async (err) => {
    if (err.response?.status === 401) useAuth.getState().logout()
    return Promise.reject(new ApiError(await getApiErrorMessage(err), err.response?.status,
      typeof err.response?.data?.code === 'string' ? err.response.data.code : undefined))
  }
)
