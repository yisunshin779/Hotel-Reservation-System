import axios from 'axios'
import { useAuth } from '../store/auth'
import { getApiErrorMessage } from './errors'

// Same-origin /api requests use Vite's proxy during local development.
// An explicit URL remains available for deployments with a separate API host.
export const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL?.trim() || '/api',
  timeout: 15000,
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
    return Promise.reject(new Error(await getApiErrorMessage(err)))
  }
)
